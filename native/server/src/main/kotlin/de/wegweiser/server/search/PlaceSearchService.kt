package de.wegweiser.server.search

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.RoutingLimits
import der.wegweiser.georouter.geometry.Distance
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.math.roundToInt

/**
 * Gefundener Ort. [lat]/[lon] taugen als Start oder Ziel einer Route: Liegt der Ort selbst zu weit
 * von jedem Weg (Park, See), ist es der nächste Punkt auf einem Weg und [wayDistanceM] sein Abstand.
 */
@Serializable
data class PlaceV1(val name: String, val detail: String, val lat: Double, val lon: Double, val wayDistanceM: Int? = null)

enum class PlaceSearchFailure(val code: String) {
    NOT_CONFIGURED("search_not_configured"),
    INVALID_QUERY("invalid_query"),
    RATE_LIMITED("rate_limited"),
    UNAVAILABLE("search_unavailable"),
}

sealed interface PlaceSearchResult {
    data class Found(val places: List<PlaceV1>) : PlaceSearchResult
    data class Failed(val reason: PlaceSearchFailure) : PlaceSearchResult
}

/**
 * Ortssuche über eine Nominatim-Instanz. Gesucht wird nur auf ausdrückliche Anfrage, nie je Tastendruck.
 * Der Abstand [minIntervalMs] zwischen zwei Anfragen, die Kennung [userAgent] und der Zwischenspeicher erfüllen
 * die Regeln der öffentlichen Instanz. Suchbegriffe stehen in keiner Fehlermeldung und keinem Log.
 */
class PlaceSearchService(
    private val client: HttpClient,
    baseUrl: String?,
    private val countries: String = DEFAULT_COUNTRIES,
    private val userAgent: String = DEFAULT_USER_AGENT,
    private val minIntervalMs: Long = DEFAULT_INTERVAL_MS,
    private val nearestWays: suspend (List<Coordinate>) -> List<Coordinate?>? = { points -> points.map { null } },
    private val timeoutMs: Long = 8_000,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val base = baseUrl?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() }
    private val lock = Any()
    private var nextSlotMs = Long.MIN_VALUE
    private val cache = object : LinkedHashMap<String, Cached>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, Cached>) = size > MAX_CACHED
    }

    private class Cached(val places: List<PlaceV1>, val untilMs: Long)

    suspend fun search(rawQuery: String): PlaceSearchResult {
        val root = base ?: return PlaceSearchResult.Failed(PlaceSearchFailure.NOT_CONFIGURED)
        val query = normalizeQuery(rawQuery) ?: return PlaceSearchResult.Failed(PlaceSearchFailure.INVALID_QUERY)
        val key = query.lowercase()
        cached(key)?.let { return PlaceSearchResult.Found(it) }
        delay(reserveSlot() ?: return PlaceSearchResult.Failed(PlaceSearchFailure.RATE_LIMITED))
        // Während des Wartens kann dieselbe Suche schon beantwortet worden sein.
        cached(key)?.let { return PlaceSearchResult.Found(it) }

        val places = try {
            withTimeoutOrNull(timeoutMs) { request(root, query) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return PlaceSearchResult.Failed(PlaceSearchFailure.UNAVAILABLE)
        // Ohne Antwort zu den Wegen gelten die Orte nur für dieses Mal, nicht eine Stunde lang.
        val ways = (if (places.isEmpty()) emptyList() else nearestWays(places.map { Coordinate(it.lat, it.lon) })) ?: return PlaceSearchResult.Found(places)
        val reachable = onWays(places, ways)
        synchronized(lock) { cache[key] = Cached(reachable, nowMs() + CACHE_MS) }
        return PlaceSearchResult.Found(reachable)
    }

    private fun cached(key: String): List<PlaceV1>? = synchronized(lock) { cache[key]?.takeIf { it.untilMs > nowMs() }?.places }

    /** Wartezeit bis zur nächsten erlaubten Anfrage; null, wenn schon zu viele anstehen. */
    private fun reserveSlot(): Long? = synchronized(lock) {
        val now = nowMs()
        val slot = maxOf(now, nextSlotMs)
        if (slot - now > MAX_WAIT_MS) return null
        nextSlotMs = slot + minIntervalMs
        slot - now
    }

    private suspend fun request(root: String, query: String): List<PlaceV1>? {
        val response = client.get("$root/search") {
            header(HttpHeaders.UserAgent, userAgent)
            parameter("q", query)
            parameter("format", "jsonv2")
            parameter("addressdetails", 1)
            parameter("limit", MAX_RESULTS)
            parameter("accept-language", "de")
            if (countries.isNotBlank()) parameter("countrycodes", countries)
        }
        return if (response.status.isSuccess()) parsePlaces(response.bodyAsText()) else null
    }

    /** Die Route muss nahe am Ort beginnen und enden; sonst lehnt der RouteValidator sie ab. */
    private fun onWays(places: List<PlaceV1>, ways: List<Coordinate?>): List<PlaceV1> = places.mapIndexed { i, place ->
        val way = ways.getOrNull(i) ?: return@mapIndexed place
        val distance = Distance.betweenM(Coordinate(place.lat, place.lon), way)
        if (distance <= RoutingLimits.SNAP_M * SNAP_MARGIN || distance > MAX_WAY_DISTANCE_M) place
        else place.copy(lat = way.lat, lon = way.lng, wayDistanceM = distance.roundToInt())
    }

    companion object {
        const val DEFAULT_COUNTRIES = "de"
        const val DEFAULT_USER_AGENT = "wegweiser-server"
        const val DEFAULT_INTERVAL_MS = 1_000L
        const val MAX_RESULTS = 5
        const val MIN_QUERY = 2
        const val MAX_QUERY = 120
        private const val MAX_WAIT_MS = 3_000L
        private const val MAX_CACHED = 200
        private const val CACHE_MS = 60 * 60 * 1_000L
        private const val SNAP_MARGIN = 0.8
        private const val MAX_WAY_DISTANCE_M = 2_000.0
    }
}

/** Leerraum zusammengefasst; null, wenn zu kurz, zu lang oder ohne Buchstaben und Ziffern. */
internal fun normalizeQuery(raw: String): String? = raw.trim().replace(Regex("\\s+"), " ").takeIf {
    it.length in PlaceSearchService.MIN_QUERY..PlaceSearchService.MAX_QUERY && it.any(Char::isLetterOrDigit) && it.none(Char::isISOControl)
}

/** null = keine gültige Antwort. Einzelne unbrauchbare Einträge fallen weg, aber nie alle stillschweigend. */
internal fun parsePlaces(body: String): List<PlaceV1>? {
    val entries = runCatching { Json.parseToJsonElement(body) as? JsonArray }.getOrNull() ?: return null
    // Die Adresse selbst vor Läden und Cafés im selben Haus: Nur sie hat keinen eigenen Namen.
    val places = entries.sortedBy { !it.text("name").isNullOrBlank() }.mapNotNull(::placeOf)
    if (places.isEmpty() && entries.isNotEmpty()) return null
    return places.fold(emptyList<PlaceV1>()) { kept, place -> if (kept.any { it.sameAs(place) }) kept else kept + place }
        .take(PlaceSearchService.MAX_RESULTS)
}

private fun PlaceV1.sameAs(other: PlaceV1) =
    name == other.name && detail == other.detail && Distance.betweenM(Coordinate(lat, lon), Coordinate(other.lat, other.lon)) < SAME_PLACE_M

private fun placeOf(entry: JsonElement): PlaceV1? {
    val lat = entry.text("lat")?.toDoubleOrNull() ?: return null
    val lon = entry.text("lon")?.toDoubleOrNull() ?: return null
    val at = runCatching { Coordinate(lat, lon) }.getOrNull() ?: return null
    val address = (entry as? JsonObject)?.get("address")
    fun part(vararg keys: String) = keys.firstNotNullOfOrNull { address.text(it)?.takeIf(String::isNotBlank) }

    val street = part("road", "pedestrian", "footway", "square")?.let { road -> listOfNotNull(road, part("house_number")).joinToString(" ") }
    val town = part("city", "town", "village", "municipality", "hamlet")
    // Kleine Orte ohne Straßennamen: „Hooge 5“ statt nur „5“.
    val name = entry.text("name")?.takeIf(String::isNotBlank) ?: street ?: town?.let { t -> part("house_number")?.let { "$t $it" } }
        ?: entry.text("display_name")?.substringBefore(',')?.takeIf(String::isNotBlank) ?: return null
    val ownStreet = street?.takeIf { it != name }
    val detail = listOfNotNull(
        ownStreet,
        town?.takeIf { it != name }?.let { listOfNotNull(part("postcode"), it).joinToString(" ") },
        // Gleichnamige Straßen einer Stadt unterscheidet erst der Stadtteil.
        part("suburb", "city_district").takeIf { ownStreet == null && it != name },
        part("state").takeIf { (town == null || town == name) && it != name },
        part("country").takeIf { part("country_code") != "de" && it != name },
    ).distinct().joinToString(", ")
    return PlaceV1(name.take(MAX_TEXT), detail.take(MAX_TEXT), at.lat, at.lng)
}

private fun JsonElement?.text(key: String): String? = ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.contentOrNull?.trim()

private const val SAME_PLACE_M = 500.0
private const val MAX_TEXT = 160

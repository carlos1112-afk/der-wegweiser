package de.wegweiser.app.planning

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.wegweiser.app.ui.Format
import der.wegweiser.georouter.contracts.RoutingJson
import der.wegweiser.georouter.platform.HttpClient
import der.wegweiser.georouter.platform.HttpResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.net.URLEncoder

/**
 * Gewählter Start oder gewähltes Ziel. Liegt der Ort selbst zu weit von jedem Weg, zeigen [lat]/[lon]
 * auf den nächsten Weg und [wayDistanceM] nennt dessen Abstand.
 */
internal data class Place(val name: String, val detail: String, val lat: Double, val lon: Double, val wayDistanceM: Int? = null) : Spot

/** Welches Ende der Route gerade gesucht wird. */
internal enum class RouteEnd(val label: String) { GOAL("Ziel"), START("Start") }

internal enum class SearchProblem { BAD_COORDINATES, TOO_SHORT, NOT_OFFERED, BUSY, NO_ANSWER, OFFLINE }

internal sealed interface SearchState {
    data object Idle : SearchState
    data object Running : SearchState
    data class Found(val places: List<Place>) : SearchState
    data class Failed(val problem: SearchProblem) : SearchState
}

/**
 * Eine laufende Ortssuche. Gesucht wird erst auf „Suchen“, nicht beim Tippen; das verlangen die Regeln des
 * Kartendienstes. Wer weitertippt oder neu sucht, bricht die alte Suche ab: Späte Antworten ersetzen nie neuere.
 */
internal class PlaceSearch(private val scope: CoroutineScope) {
    var end by mutableStateOf(RouteEnd.GOAL)
        private set
    var query by mutableStateOf("")
        private set
    var state: SearchState by mutableStateOf(SearchState.Idle)
        private set

    /** Zählt jede gescheiterte Suche, auch wenn derselbe Fehler zweimal kommt. */
    var failures by mutableIntStateOf(0)
        private set
    private var job: Job? = null

    fun open(end: RouteEnd, query: String = "") {
        this.end = end
        type(query)
    }

    fun type(text: String) {
        job?.cancel()
        query = text.take(MAX_QUERY)
        state = SearchState.Idle
    }

    /** Koordinaten brauchen keine Suche und kommen sofort zurück; alles andere landet später in [state]. */
    fun submit(lookup: suspend (String) -> SearchState): Place? {
        job?.cancel()
        val text = query.trim()
        if (coordinatePair(text) != null) {
            return coordinatePlace(text).also { show(if (it == null) SearchState.Failed(SearchProblem.BAD_COORDINATES) else SearchState.Idle) }
        }
        if (text.count(Char::isLetterOrDigit) < MIN_QUERY) {
            show(SearchState.Failed(SearchProblem.TOO_SHORT))
            return null
        }
        state = SearchState.Running
        job = scope.launch {
            val answer = lookup(text)
            // Die Antwort kann noch eintreffen, nachdem schon abgebrochen wurde.
            ensureActive()
            show(answer)
        }
        return null
    }

    private fun show(result: SearchState) {
        state = result
        if (result is SearchState.Failed) failures++
    }

    companion object {
        /** Wie der Server: Mehr nimmt er nicht an. */
        const val MAX_QUERY = 120
        const val MIN_QUERY = 2
    }
}

/** Überlebt Drehen und Seitenwechsel. */
internal val placeSearch = PlaceSearch(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))

/** „52.5200, 13.4050“ als Ort; null, wenn es keine Koordinaten sind oder sie außerhalb der Erde liegen. */
internal fun coordinatePlace(text: String): Place? {
    val (lat, lon) = coordinatePair(text) ?: return null
    return Place("$lat, $lon", "Koordinaten", lat.coordinate(MAX_LAT) ?: return null, lon.coordinate(MAX_LON) ?: return null)
}

/** Fragt den eigenen Server; der Suchtext geht an niemanden sonst. */
internal suspend fun searchPlaces(http: HttpClient, baseUrl: String, query: String): SearchState = try {
    searchAnswer(http.get(baseUrl.trimEnd('/') + "/v1/places/search?q=" + URLEncoder.encode(query, "UTF-8")))
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    SearchState.Failed(SearchProblem.OFFLINE)
}

/** „Nichts gefunden“ nur, wenn der Server das wirklich sagt; alles Unverständliche ist ein Fehler. */
internal fun searchAnswer(response: HttpResponse): SearchState {
    val root = runCatching { RoutingJson.parseToJsonElement(response.body) as? JsonObject }.getOrNull()
    val entries = root?.get("places") as? JsonArray
    if (response.isSuccessful && root.primitive("ok")?.booleanOrNull == true && entries != null) {
        val places = entries.mapNotNull(::placeOf)
        return if (places.isEmpty() && entries.isNotEmpty()) SearchState.Failed(SearchProblem.NO_ANSWER) else SearchState.Found(places)
    }
    return SearchState.Failed(
        when {
            // 404: ein älterer Server ohne Ortssuche.
            response.statusCode == 404 || root.primitive("errorCode")?.contentOrNull == "search_not_configured" -> SearchProblem.NOT_OFFERED
            response.statusCode == 429 -> SearchProblem.BUSY
            response.statusCode == 400 -> SearchProblem.TOO_SHORT
            else -> SearchProblem.NO_ANSWER
        },
    )
}

internal fun JsonElement?.primitive(key: String): JsonPrimitive? = (this as? JsonObject)?.get(key) as? JsonPrimitive

private fun placeOf(entry: JsonElement): Place? {
    val name = entry.primitive("name")?.contentOrNull?.takeIf(String::isNotBlank) ?: return null
    val lat = entry.primitive("lat")?.doubleOrNull?.takeIf { it in -MAX_LAT..MAX_LAT } ?: return null
    val lon = entry.primitive("lon")?.doubleOrNull?.takeIf { it in -MAX_LON..MAX_LON } ?: return null
    return Place(name, entry.primitive("detail")?.contentOrNull.orEmpty(), lat, lon, entry.primitive("wayDistanceM")?.intOrNull?.takeIf { it > 0 })
}

/** Ehrlich sagen, dass die Route nicht bis an den Ort selbst reicht. */
internal fun wayNote(place: Place, end: RouteEnd): String? = place.wayDistanceM?.let {
    val verb = if (end == RouteEnd.GOAL) "endet" else "beginnt"
    // Zahl und Einheit bleiben in einer Zeile.
    "Route $verb am nächsten Weg, ${Format.distance(it.toDouble()).replace(' ', '\u00A0')} entfernt"
}

/** Überschrift und Hilfe zu einem Fehler. */
internal fun problemText(problem: SearchProblem): Pair<String, String> = when (problem) {
    SearchProblem.BAD_COORDINATES -> "Koordinaten ungültig" to "Breite von -90 bis 90, Länge von -180 bis 180, zum Beispiel 52.52, 13.40."
    SearchProblem.TOO_SHORT -> "Suchtext zu kurz" to "Gib einen Namen oder eine Adresse ein."
    SearchProblem.NOT_OFFERED -> "Ortssuche nicht verfügbar" to "Dieser Server hat noch keine Ortssuche. Koordinaten wie 52.52, 13.40 gehen trotzdem."
    SearchProblem.BUSY -> "Zu viele Anfragen" to "Versuch es gleich noch einmal."
    SearchProblem.NO_ANSWER -> "Suche antwortet nicht" to "Versuch es später noch einmal. Koordinaten wie 52.52, 13.40 gehen trotzdem."
    SearchProblem.OFFLINE -> "Server nicht erreichbar" to "Prüfe Verbindung und Server-Adresse."
}

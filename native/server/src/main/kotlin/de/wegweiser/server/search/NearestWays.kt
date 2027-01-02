package de.wegweiser.server.search

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.RoutingLimits
import der.wegweiser.georouter.geometry.Distance
import io.ktor.client.HttpClient
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.roundToInt

/**
 * Nächster mit dem Rad befahrbarer Punkt zu jedem Ort, aus Valhallas /locate. Nur eine Hilfe: Ohne Antwort (null)
 * bleibt jeder Ort, wo er ist, und die Suche liefert trotzdem ihre Treffer.
 */
class NearestWays(private val client: HttpClient, baseUrl: String, private val timeoutMs: Long = 4_000) {
    private val base = baseUrl.trim().trimEnd('/')

    suspend fun find(points: List<Coordinate>): List<Coordinate?>? = try {
        withTimeoutOrNull(timeoutMs) {
            val response = client.post("$base/locate") {
                contentType(ContentType.Application.Json)
                setBody("""{"locations":[${points.joinToString(",") { """{"lat":${it.lat},"lon":${it.lng}}""" }}],"costing":"bicycle","verbose":false}""")
            }
            if (response.status.isSuccess()) parseNearestWays(points, response.bodyAsText()) else null
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

/** Punkt, an dem eine Route beginnen oder enden kann; [wayDistanceM] nur, wenn er dafür verschoben wurde. */
@Serializable
data class WayPointV1(val lat: Double, val lon: Double, val wayDistanceM: Int? = null)

/** Die Route muss nahe an Start und Ziel beginnen und enden; sonst lehnt der RouteValidator sie ab. */
internal fun reachable(point: Coordinate, way: Coordinate?): WayPointV1 {
    val distance = way?.let { Distance.betweenM(point, it) }
    if (distance == null || distance <= RoutingLimits.SNAP_M * SNAP_MARGIN || distance > MAX_WAY_DISTANCE_M) return WayPointV1(point.lat, point.lng)
    return WayPointV1(way.lat, way.lng, distance.roundToInt())
}

private const val SNAP_MARGIN = 0.8
private const val MAX_WAY_DISTANCE_M = 2_000.0

internal fun parseNearestWays(points: List<Coordinate>, body: String): List<Coordinate?>? {
    val answers = (Json.parseToJsonElement(body) as? JsonArray)?.takeIf { it.size == points.size } ?: return null
    return points.mapIndexed { i, point ->
        ((answers[i] as? JsonObject)?.get("edges") as? JsonArray).orEmpty().mapNotNull { edge ->
            fun number(key: String) = ((edge as? JsonObject)?.get(key) as? JsonPrimitive)?.doubleOrNull
            runCatching { Coordinate(number("correlated_lat")!!, number("correlated_lon")!!) }.getOrNull()
        }.minByOrNull { Distance.betweenM(point, it) }
    }
}

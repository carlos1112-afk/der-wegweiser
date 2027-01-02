package de.wegweiser.server.search

import der.wegweiser.georouter.contracts.Coordinate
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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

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

internal fun parseNearestWays(points: List<Coordinate>, body: String): List<Coordinate?>? {
    val answers = (Json.parseToJsonElement(body) as? JsonArray)?.takeIf { it.size == points.size } ?: return null
    return points.mapIndexed { i, point ->
        ((answers[i] as? JsonObject)?.get("edges") as? JsonArray).orEmpty().mapNotNull { edge ->
            fun number(key: String) = ((edge as? JsonObject)?.get(key) as? JsonPrimitive)?.doubleOrNull
            runCatching { Coordinate(number("correlated_lat")!!, number("correlated_lon")!!) }.getOrNull()
        }.minByOrNull { Distance.betweenM(point, it) }
    }
}

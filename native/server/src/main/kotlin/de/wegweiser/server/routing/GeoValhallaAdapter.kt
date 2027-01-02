package de.wegweiser.server.routing

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.ManeuverAction
import der.wegweiser.georouter.contracts.ManeuverV1
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.geometry.Distance
import de.wegweiser.core.routing.PolylineCodec
import io.ktor.client.HttpClient
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.MessageDigest

/**
 * A3.1: georouter-nativer Valhalla-Adapter. Liefert validierte, gehashte [ValidatedRouteV1]
 * über [der.wegweiser.georouter.validation.RouteValidator]. Reine Online-Engine; keine Luftlinie.
 * Eigene Datei, damit der alte core-Pfad unberührt bleibt (S2 löst ihn ab).
 */
class GeoValhallaAdapter(
    private val client: HttpClient,
    private val baseUrl: String?,
    private val engineVersion: String = "valhalla-http",
    private val json: Json = Json { ignoreUnknownKeys = true },
) {

    suspend fun plan(request: RouteRequestV1): Result<ValidatedRouteV1> {
        val base = baseUrl?.trim()?.trimEnd('/')
        if (base.isNullOrBlank()) {
            return Result.failure(IllegalStateException("valhalla_not_configured"))
        }
        val body = buildRequestJson(request) ?: return Result.failure(IllegalArgumentException("unsupported request"))
        return try {
            val response = client.post("$base/route") {
                contentType(ContentType.Application.Json)
                setBody(body)
            }
            if (!response.status.isSuccess()) {
                return Result.failure(IllegalStateException("valhalla_http_${response.status.value}"))
            }
            parseAndValidate(request, response.bodyAsText())
        } catch (e: Exception) {
            Result.failure(IllegalStateException("valhalla_unreachable: ${e.message}"))
        }
    }

    /** Aus einer rohen Valhalla-Antwort einen gehashten georouter-ValidatedRouteV1 bauen. */
    internal suspend fun parseAndValidate(request: RouteRequestV1, responseJson: String): Result<ValidatedRouteV1> {
        val root = runCatching { json.parseToJsonElement(responseJson).jsonObject }.getOrNull()
            ?: return Result.failure(IllegalStateException("valhalla_bad_json"))
        if (root.containsKey("error") || root.containsKey("error_code")) {
            return Result.failure(IllegalStateException("valhalla_error"))
        }
        val legs = root["trip"]?.jsonObject?.get("legs")?.jsonArray
            ?: return Result.failure(IllegalStateException("valhalla_no_legs"))
        if (legs.isEmpty()) return Result.failure(IllegalStateException("valhalla_empty_legs"))

        val geometry = ArrayList<Coordinate>()
        val maneuvers = ArrayList<ManeuverV1>()
        var duration = 0.0
        for (legEl in legs) {
            val leg = legEl.jsonObject
            val shape = leg["shape"]?.jsonPrimitive?.content
            val legPoints = if (!shape.isNullOrBlank()) PolylineCodec.decode(shape, precision = 6) else emptyList()
            val offset = geometry.size
            legPoints.forEach { geometry.add(Coordinate(it.lat, it.lon)) }
            leg["summary"]?.jsonObject?.get("time")?.jsonPrimitive?.doubleOrNull?.let { duration += it }
            leg["maneuvers"]?.jsonArray?.forEach { manEl ->
                val m = manEl.jsonObject
                val instruction = m["instruction"]?.jsonPrimitive?.content
                    ?: return Result.failure(IllegalStateException("valhalla_missing_instruction"))
                val shapeIndex = m["begin_shape_index"]?.jsonPrimitive?.intOrNull
                    ?: return Result.failure(IllegalStateException("valhalla_missing_shape_index"))
                val combinedIndex = offset + shapeIndex
                if (combinedIndex !in geometry.indices) {
                    return Result.failure(IllegalStateException("valhalla_maneuver_index_oob"))
                }
                val action = actionOf(m["type"]?.jsonPrimitive?.intOrNull, m["type"]?.jsonPrimitive?.content)
                // distanceAlongM wird nach Aufbau der kumulativen Distanzen gesetzt.
                maneuvers.add(
                    ManeuverV1(
                        geometryIndex = combinedIndex,
                        distanceAlongM = 0.0,
                        action = action,
                        instruction = instruction,
                    ),
                )
            }
        }
        if (geometry.size < 2) return Result.failure(IllegalStateException("valhalla_geometry_short"))

        val cum = Distance.cumulative(geometry)
        val totalM = cum.last()
        if (!totalM.isFinite() || totalM <= 0.0) return Result.failure(IllegalStateException("valhalla_zero_length"))
        val withDistances = maneuvers.map { it.copy(distanceAlongM = cum[it.geometryIndex]) }

        val candidate = GeoRouterPlanning.valhallaCandidate(
            requestId = request.requestId,
            id = "valhalla-" + sha256(responseJson).take(12),
            geometry = geometry,
            distanceMeters = totalM,
            durationSeconds = duration,
            maneuvers = withDistances,
            engineVersion = engineVersion,
            profile = request.profile.bike,
        )
        return runCatching { GeoRouterPlanning.validate(request, candidate) }
            .fold(onSuccess = { Result.success(it) }, onFailure = { Result.failure(it) })
    }

    /**
     * Valhalla liefert `type` als Integer-Code (nicht als String): 9 slight-right, 10/11/12 right,
     * 13/14/15 left, 16 slight-left, 26/27 roundabout, 4/5/6 arrive; 18/20/23 Auffahrt, Ausfahrt und
     * „halten“ nach rechts, 19/21/24 nach links; Rest = straight.
     * String-Fallback nur ergänzend für ältere Fixtures.
     */
    private fun actionOf(code: Int?, name: String?): ManeuverAction = when (code) {
        9, 18, 20, 23 -> ManeuverAction.SLIGHT_RIGHT
        10, 11, 12 -> ManeuverAction.TURN_RIGHT
        13, 14, 15 -> ManeuverAction.TURN_LEFT
        16, 19, 21, 24 -> ManeuverAction.SLIGHT_LEFT
        26, 27 -> ManeuverAction.ROUNDABOUT
        4, 5, 6 -> ManeuverAction.ARRIVE
        null -> when (name?.trim()?.lowercase()) {
            "left", "sharp left" -> ManeuverAction.TURN_LEFT
            "right", "sharp right" -> ManeuverAction.TURN_RIGHT
            "slight left" -> ManeuverAction.SLIGHT_LEFT
            "slight right" -> ManeuverAction.SLIGHT_RIGHT
            "roundabout", "roundabout enter", "roundabout exit" -> ManeuverAction.ROUNDABOUT
            "destination", "arrive" -> ManeuverAction.ARRIVE
            else -> ManeuverAction.STRAIGHT
        }
        else -> ManeuverAction.STRAIGHT
    }

    private fun buildRequestJson(request: RouteRequestV1): String? {
        val destination = request as? RouteRequestV1.Destination ?: return null
        val costing = when (request.profile.bike) {
            "bicycle", "bike", "ebike", "pedelec" -> "bicycle"
            "pedestrian", "foot" -> "pedestrian"
            else -> "bicycle"
        }
        fun loc(lat: Double, lng: Double) = """{"lat":$lat,"lon":$lng}"""
        val pts = buildList {
            add(loc(request.start.lat, request.start.lng))
            request.mandatoryStops.forEach { add(loc(it.lat, it.lng)) }
            add(loc(destination.destination.lat, destination.destination.lng))
        }
        return """{"locations":[${pts.joinToString(",")}],"costing":"$costing","directions_options":{"units":"kilometers","language":"de-DE"}}"""
    }

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
package de.wegweiser.server.routing

import de.wegweiser.core.data.RoutingEnginePort
import de.wegweiser.core.data.RoutingEngineResult
import de.wegweiser.core.geo.GeoPoint
import de.wegweiser.core.routing.GuidanceCapability
import de.wegweiser.core.routing.Maneuver
import de.wegweiser.core.routing.PolylineCodec
import de.wegweiser.core.routing.RouteCandidateV1
import de.wegweiser.core.routing.RouteKind
import de.wegweiser.core.routing.RouteMetricsFactory
import de.wegweiser.core.routing.RoutePlanRequestV1
import de.wegweiser.core.routing.ValidatedRouteV1
import de.wegweiser.core.validation.RouteValidation
import de.wegweiser.core.validation.ValidationOutcome
import io.ktor.client.HttpClient
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.security.MessageDigest

/**
 * Valhalla HTTP `/route` adapter. Fail-closed if base URL missing or response invalid.
 * Never invents air-line geometry.
 */
class ValhallaHttpException(val status: Int, message: String) : RuntimeException(message)

class ValhallaAdapter(
    private val client: HttpClient,
    private val baseUrl: String?,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val engineVersion: String = "valhalla-http",
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) : RoutingEnginePort {

    override suspend fun plan(request: RoutePlanRequestV1): RoutingEngineResult {
        val base = baseUrl?.trim()?.trimEnd('/')
        if (base.isNullOrBlank()) {
            return RoutingEngineResult.Failure(
                code = "valhalla_not_configured",
                message = "Set VALHALLA_URL to a reachable Valhalla base (e.g. http://127.0.0.1:8002)",
            )
        }
        if (request.profileId !in setOf("bicycle", "bike", "ebike", "pedelec", "pedestrian", "foot")) {
            return RoutingEngineResult.Failure("unsupported_profile", "Unsupported routing profile")
        }
        val body = buildRequestJson(request)
        return try {
            val text = try {
                val response = client.post("$base/route") {
                    contentType(ContentType.Application.Json)
                    setBody(body)
                }
                if (!response.status.isSuccess()) {
                    throw ValhallaHttpException(response.status.value, "Valhalla HTTP ${response.status.value}")
                }
                response.bodyAsText()
            } catch (e: ValhallaHttpException) {
                throw e
            } catch (_: Exception) {
                postRoute(base, body)
            }
            parseAndValidate(request, text)
        } catch (e: ValhallaHttpException) {
            RoutingEngineResult.Failure("valhalla_http_${e.status}", e.message ?: "Valhalla HTTP ${e.status}")
        } catch (e: Exception) {
            RoutingEngineResult.Failure(
                code = "valhalla_unreachable",
                message = e.message ?: "Valhalla request failed",
            )
        }
    }

    internal fun parseAndValidate(request: RoutePlanRequestV1, responseJson: String): RoutingEngineResult {
        val root = runCatching { json.parseToJsonElement(responseJson).jsonObject }.getOrNull()
            ?: return RoutingEngineResult.Failure("valhalla_bad_json", "response is not JSON object")
        if (root.containsKey("error") || root.containsKey("error_code")) {
            val msg = root["error"]?.jsonPrimitive?.content ?: "valhalla error"
            return RoutingEngineResult.Failure("valhalla_error", msg)
        }
        val trip = root["trip"]?.jsonObject
            ?: return RoutingEngineResult.Failure("valhalla_no_trip", "missing trip")
        val legs = trip["legs"]?.jsonArray
            ?: return RoutingEngineResult.Failure("valhalla_no_legs", "missing legs")
        if (legs.isEmpty()) {
            return RoutingEngineResult.Failure("valhalla_empty_legs", "empty legs")
        }
        val geometry = mutableListOf<GeoPoint>()
        val maneuvers = mutableListOf<Maneuver>()
        var invalidManeuver = false
        var duration = 0.0
        var lengthKm = 0.0
        var elevGain: Double? = null
        var elevLoss: Double? = null
        legs.forEachIndexed { legIndex, legEl ->
            val leg = legEl.jsonObject
            val shape = leg["shape"]?.jsonPrimitive?.content
            val legGeometry = if (!shape.isNullOrBlank()) PolylineCodec.decode(shape, precision = 6) else emptyList()
            geometry += legGeometry
            val summary = leg["summary"]?.jsonObject
            summary?.get("time")?.jsonPrimitive?.doubleOrNull?.let { duration += it }
            summary?.get("length")?.jsonPrimitive?.doubleOrNull?.let { lengthKm += it }
            // optional elevation if present
            summary?.get("max_elev") // ignore fake
            leg["maneuvers"]?.jsonArray?.forEach { manEl ->
                val m = manEl.jsonObject
                val instruction = m["instruction"]?.jsonPrimitive?.content
                if (instruction.isNullOrBlank()) { invalidManeuver = true; return@forEach }
                val idx = maneuvers.size
                val shapeIndex = m["begin_shape_index"]?.jsonPrimitive?.intOrNull
                val point = shapeIndex?.let { legGeometry.getOrNull(it) }
                if (point == null) { invalidManeuver = true; return@forEach }
                maneuvers += Maneuver(
                    index = idx,
                    instruction = instruction,
                    point = point,
                    distanceMetersToNext = m["length"]?.jsonPrimitive?.doubleOrNull?.let { it * 1000.0 },
                )
            }
        }
        if (invalidManeuver) return RoutingEngineResult.Failure("invalid_maneuver", "Invalid maneuver index or instruction")
        if (geometry.size < 2) {
            return RoutingEngineResult.Failure(
                code = "valhalla_no_geometry",
                message = "decoded geometry too short — refusing air-line fallback",
            )
        }
        val metrics = RouteMetricsFactory.fromGeometry(
            geometry = geometry,
            durationSeconds = duration.takeIf { it > 0 },
            elevationGainMeters = elevGain,
            elevationLossMeters = elevLoss,
            energyWh = null,
            headwindFactor = null,
            source = "valhalla",
        )
        val candidate = RouteCandidateV1(
            id = "valhalla-${hash(request)}",
            geometry = geometry,
            maneuvers = maneuvers,
            metrics = metrics,
            engineId = "valhalla",
            engineVersion = engineVersion,
            profileId = request.profileId,
            guidanceCapability = if (maneuvers.isNotEmpty()) {
                GuidanceCapability.turn_by_turn
            } else {
                GuidanceCapability.track
            },
            kind = RouteKind.free,
        )
        val requestId = "req-${hash(request)}"
        val contentHash = sha256(responseJson).take(16)
        return when (
            val outcome = RouteValidation.validate(
                candidate = candidate,
                requestId = requestId,
                contentHash = contentHash,
                nowEpochMs = clockMs(),
                requireTurnByTurn = request.preferTurnByTurn,
            )
        ) {
            is ValidationOutcome.Ok -> RoutingEngineResult.Success(listOf(outcome.route))
            is ValidationOutcome.Rejected -> RoutingEngineResult.Failure(
                code = "validation_rejected",
                message = outcome.reasons.joinToString(","),
            )
        }
    }

    private fun buildRequestJson(request: RoutePlanRequestV1): String {
        val costing = when (request.profileId) {
            "bicycle", "bike", "ebike", "pedelec" -> "bicycle"
            "pedestrian", "foot" -> "pedestrian"
            else -> "bicycle"
        }
        val locations = buildString {
            append("[")
            fun loc(p: GeoPoint) = """{"lat":${p.lat},"lon":${p.lon}}"""
            append(loc(request.origin))
            request.via.forEach { append(","); append(loc(it)) }
            append(","); append(loc(request.destination))
            append("]")
        }
        return """{"locations":$locations,"costing":"$costing","directions_options":{"units":"kilometers"}}"""
    }

    private fun hash(request: RoutePlanRequestV1): String =
        sha256("${request.origin}-${request.destination}-${request.via}-${request.profileId}-${request.preferTurnByTurn}").take(12)

    private fun postRoute(base: String, body: String): String {
        // JDK client: Ktor CIO failed TLS handshakes against public Valhalla (2026-12-16).
        val http = java.net.http.HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(5))
            .build()
        val request = java.net.http.HttpRequest.newBuilder()
            .uri(java.net.URI.create("$base/route"))
            .timeout(java.time.Duration.ofSeconds(20))
            .header("Content-Type", "application/json")
            .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body))
            .build()
        val response = http.send(request, java.net.http.HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() !in 200..299) {
            throw ValhallaHttpException(response.statusCode(), "Valhalla HTTP ${response.statusCode()}")
        }
        return response.body()
    }

    private fun sha256(s: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}

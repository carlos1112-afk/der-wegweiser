package de.wegweiser.server.routing

import de.wegweiser.core.data.RoutingEnginePort
import de.wegweiser.core.data.RoutingEngineResult
import de.wegweiser.core.geo.GeoPoint
import de.wegweiser.core.routing.GuidanceCapability
import de.wegweiser.core.routing.Maneuver
import de.wegweiser.core.routing.RouteCandidateV1
import de.wegweiser.core.routing.RouteKind
import de.wegweiser.core.routing.RouteMetricsFactory
import de.wegweiser.core.routing.RoutePlanRequestV1
import de.wegweiser.core.validation.RouteValidation
import de.wegweiser.core.validation.ValidationOutcome
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.serialization.json.*
import java.security.MessageDigest

/**
 * BRouter HTTP `brouter?lonlats=...&profile=...&format=geojson` adapter.
 * Fail-closed without base URL or valid geometry. No air-line fallback.
 */
class BRouterAdapter(
    private val client: HttpClient,
    private val baseUrl: String?,
    private val engineVersion: String = "brouter-http",
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) : RoutingEnginePort {

    override suspend fun plan(request: RoutePlanRequestV1): RoutingEngineResult {
        val base = baseUrl?.trim()?.trimEnd('/')
        if (base.isNullOrBlank()) {
            return RoutingEngineResult.Failure(
                code = "brouter_not_configured",
                message = "Set BROUTER_URL (e.g. http://127.0.0.1:17777/brouter)",
            )
        }
        val lonlats = buildList {
            add("${request.origin.lon},${request.origin.lat}")
            request.via.forEach { add("${it.lon},${it.lat}") }
            add("${request.destination.lon},${request.destination.lat}")
        }.joinToString("|")
        val profile = when (request.profileId) {
            "trekking", "bicycle", "bike", "ebike" -> "trekking"
            "fastbike" -> "fastbike"
            else -> return RoutingEngineResult.Failure("unsupported_profile", "Unsupported routing profile")
        }
        val url = "$base?lonlats=$lonlats&profile=$profile&alternativeidx=0&format=geojson"
        return try {
            val response = client.get(url)
            if (!response.status.isSuccess()) {
                return RoutingEngineResult.Failure(
                    "brouter_http_${response.status.value}",
                    "BRouter HTTP ${response.status.value}",
                )
            }
            parseGeoJson(request, response.bodyAsText())
        } catch (e: Exception) {
            RoutingEngineResult.Failure("brouter_unreachable", e.message ?: "BRouter failed")
        }
    }

    internal fun parseGeoJson(request: RoutePlanRequestV1, geoJson: String): RoutingEngineResult {
        val geometry = try {
            val root = Json.parseToJsonElement(geoJson).jsonObject
            require(root["type"]?.jsonPrimitive?.content == "FeatureCollection")
            val features = root.getValue("features").jsonArray
            require(features.size == 1)
            val shape = features.single().jsonObject.getValue("geometry").jsonObject
            require(shape["type"]?.jsonPrimitive?.content == "LineString")
            shape.getValue("coordinates").jsonArray.map { element ->
                val coords = element.jsonArray
                require(coords.size >= 2)
                GeoPoint(coords[1].jsonPrimitive.double, coords[0].jsonPrimitive.double)
            }
        } catch (_: Exception) {
            return RoutingEngineResult.Failure("brouter_invalid_geojson", "Invalid route geometry")
        }
        if (geometry.size < 2) {
            return RoutingEngineResult.Failure(
                "brouter_geometry_short",
                "geometry too short — refusing air-line",
            )
        }
        // BRouter geojson often lacks rich maneuvers → track unless messages present
        val maneuvers = emptyList<Maneuver>()
        val metrics = RouteMetricsFactory.fromGeometry(
            geometry = geometry,
            source = "brouter",
        )
        val candidate = RouteCandidateV1(
            id = "brouter-${sha(request).take(12)}",
            geometry = geometry,
            maneuvers = maneuvers,
            metrics = metrics,
            engineId = "brouter",
            engineVersion = engineVersion,
            profileId = request.profileId,
            guidanceCapability = GuidanceCapability.track,
            kind = RouteKind.free,
        )
        // preferTurnByTurn would reject track — honest: if user wants TbT, fail unless maneuvers
        val requireTbT = request.preferTurnByTurn
        return when (
            val outcome = RouteValidation.validate(
                candidate = candidate,
                requestId = "req-${sha(request).take(12)}",
                contentHash = sha(geoJson).take(16),
                nowEpochMs = clockMs(),
                requireTurnByTurn = requireTbT,
            )
        ) {
            is ValidationOutcome.Ok -> RoutingEngineResult.Success(listOf(outcome.route))
            is ValidationOutcome.Rejected -> {
                RoutingEngineResult.Failure("validation_rejected", outcome.reasons.joinToString(","))
            }
        }
    }

    private fun sha(request: RoutePlanRequestV1): String =
        sha("${request.origin}-${request.destination}-${request.via}-${request.profileId}-${request.preferTurnByTurn}")

    private fun sha(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
            .joinToString("") { "%02x".format(it) }
}

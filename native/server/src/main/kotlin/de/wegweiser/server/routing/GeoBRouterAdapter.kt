package de.wegweiser.server.routing

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.Engine
import der.wegweiser.georouter.contracts.ExecutionMode
import der.wegweiser.georouter.contracts.MetricQuality
import der.wegweiser.georouter.contracts.MetricV1
import der.wegweiser.georouter.contracts.RouteCandidateV1
import der.wegweiser.georouter.contracts.RouteMetricsV1
import der.wegweiser.georouter.contracts.RouteProvenance
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.geometry.Distance
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.MessageDigest

/**
 * A3.2: georouter-nativer BRouter-Adapter (GeoJSON). Liefert validierte, gehashte Route.
 * BRouter-GeoJSON trägt keine Manöver/Dauer -> guidance TRACK, Dauer/Energie UNKNOWN (keine Fakes).
 */
class GeoBRouterAdapter(
    private val client: HttpClient,
    private val baseUrl: String?,
    private val engineVersion: String = "brouter-http",
    private val json: Json = Json { ignoreUnknownKeys = true },
) {

    suspend fun plan(request: RouteRequestV1): Result<ValidatedRouteV1> {
        val base = baseUrl?.trim()?.trimEnd('/')
        if (base.isNullOrBlank()) return Result.failure(IllegalStateException("brouter_not_configured"))
        val destination = request as? RouteRequestV1.Destination ?: return Result.failure(IllegalArgumentException("unsupported request"))
        val profile = profileOf(request.profile.bike) ?: return Result.failure(IllegalArgumentException("unsupported_profile"))
        val lonlats = buildList {
            add("${request.start.lng},${request.start.lat}")
            request.mandatoryStops.forEach { add("${it.lng},${it.lat}") }
            add("${destination.destination.lng},${destination.destination.lat}")
        }.joinToString("|")
        val url = "$base?lonlats=$lonlats&profile=$profile&alternativeidx=0&format=geojson"
        return try {
            val response = client.get(url)
            if (!response.status.isSuccess()) return Result.failure(IllegalStateException("brouter_http_${response.status.value}"))
            parseGeoJson(request, response.bodyAsText())
        } catch (e: Exception) {
            Result.failure(IllegalStateException("brouter_unreachable: ${e.message}"))
        }
    }

    internal suspend fun parseGeoJson(request: RouteRequestV1, geoJson: String): Result<ValidatedRouteV1> {
        val geometry = runCatching {
            val root = json.parseToJsonElement(geoJson).jsonObject
            require(root["type"]?.jsonPrimitive?.content == "FeatureCollection")
            val features = root.getValue("features").jsonArray
            require(features.size == 1)
            val shape = features.single().jsonObject.getValue("geometry").jsonObject
            require(shape["type"]?.jsonPrimitive?.content == "LineString")
            shape.getValue("coordinates").jsonArray.map { el ->
                val c = el.jsonArray
                require(c.size >= 2)
                Coordinate(lat = c[1].jsonPrimitive.double, lng = c[0].jsonPrimitive.double)
            }
        }.getOrNull() ?: return Result.failure(IllegalStateException("brouter_invalid_geojson"))
        if (geometry.size < 2) return Result.failure(IllegalStateException("brouter_geometry_short"))

        val totalM = Distance.cumulative(geometry).last()
        if (!totalM.isFinite() || totalM <= 0.0) return Result.failure(IllegalStateException("brouter_zero_length"))

        val candidate = RouteCandidateV1(
            version = 1,
            id = "brouter-" + sha256(geoJson).take(12),
            requestId = request.requestId,
            execution = ExecutionMode.ONLINE,
            geometry = geometry,
            metrics = RouteMetricsV1(
                distanceM = MetricV1(totalM, MetricQuality.KNOWN, "brouter"),
                ascentM = MetricV1(null, MetricQuality.UNKNOWN),
                durationS = MetricV1(null, MetricQuality.UNKNOWN),
                energyWh = MetricV1(null, MetricQuality.UNKNOWN),
            ),
            maneuvers = emptyList(),
            provenance = RouteProvenance(Engine.BROUTER, engineVersion, engineVersion, request.profile.bike),
            criteriaFindings = emptyList(),
        )
        return runCatching { GeoRouterPlanning.validate(request, candidate) }
            .fold(onSuccess = { Result.success(it) }, onFailure = { Result.failure(it) })
    }

    private fun profileOf(bike: String): String? = when (bike) {
        "trekking", "bicycle", "bike", "ebike" -> "trekking"
        "fastbike" -> "fastbike"
        else -> null
    }

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
package der.wegweiser.georouter.planning

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.Engine
import der.wegweiser.georouter.contracts.ExecutionMode
import der.wegweiser.georouter.contracts.MetricQuality
import der.wegweiser.georouter.contracts.MetricV1
import der.wegweiser.georouter.contracts.PlanningMode
import der.wegweiser.georouter.contracts.ROUTING_CONSENT_VERSION
import der.wegweiser.georouter.contracts.RouteCandidateV1
import der.wegweiser.georouter.contracts.RouteMetricsV1
import der.wegweiser.georouter.contracts.RouteProvenance
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.RoutingCapabilitiesV1
import der.wegweiser.georouter.contracts.RoutingError
import der.wegweiser.georouter.contracts.RoutingErrorCode
import der.wegweiser.georouter.contracts.RoutingJson
import der.wegweiser.georouter.contracts.RoutingLimits
import der.wegweiser.georouter.contracts.SurfacePreference
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.geometry.Distance
import der.wegweiser.georouter.platform.HttpClient
import der.wegweiser.georouter.platform.HttpResponse
import der.wegweiser.georouter.validation.RouteValidator
import der.wegweiser.georouter.validation.parseRouteRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/**
 * Online-Planung über das Betreiber-Backend (Callable `computeFreeRoute`, 0 Token).
 * Der Request wird als echter RouteRequestV1 serialisiert (kein handgebautes JSON) und in
 * den Firebase-Callable-Umschlag `{"data": ...}` gelegt. Antworten werden lokal gegen den
 * Request validiert; unvollständige Antworten werden verworfen, nie durch Luftlinien ersetzt.
 */
class FreeRoutePlanner(
    private val httpClient: HttpClient,
    private val endpoint: String,
    override val capabilities: RoutingCapabilitiesV1,
    private val engineVersion: String,
    private val dataVersion: String
) : RoutePlanner {

    private val mutex = Mutex()
    private var generation = 0L

    override suspend fun isAvailable(): Boolean = capabilities.freeEnabled

    override suspend fun plan(request: RouteRequestV1): Result<ValidatedRouteV1> {
        if (!capabilities.freeEnabled) {
            return Result.failure(RoutingError(RoutingErrorCode.UNAVAILABLE, "free routing disabled"))
        }
        // Normalisierter, validierter Request (wie TS parseRouteRequest am Callable-Rand).
        val parsedRequest = try {
            val encoded = RoutingJson.encodeToString(RouteRequestV1.serializer(), request)
            parseRouteRequest(encoded)
        } catch (e: RoutingError) {
            return Result.failure(e)
        } catch (e: Exception) {
            return Result.failure(RoutingError(RoutingErrorCode.INVALID_REQUEST, e.message ?: "invalid request"))
        }
        // Gleiche Grenze wie assertFreeRequestBoundary im TS-Handler: personalisierte
        // Kriterien werden schon clientseitig vor dem Netzaufruf abgewiesen.
        personalizedFreeBoundary(parsedRequest)?.let { return Result.failure(it) }
        if (parsedRequest.planning != PlanningMode.STANDARD) {
            return Result.failure(RoutingError(RoutingErrorCode.PREMIUM_UNAVAILABLE, "KI-Planung ist Premium"))
        }
        if (parsedRequest.profile.consentVersion != ROUTING_CONSENT_VERSION.toString()) {
            return Result.failure(RoutingError(RoutingErrorCode.CONSENT_REQUIRED, "aktuelle Einwilligung erforderlich"))
        }
        if (parsedRequest !is RouteRequestV1.Destination) {
            return Result.failure(RoutingError(RoutingErrorCode.NO_MATCHING_ROUTE, "Rundtouren benötigen bestätigte Netzanker."))
        }

        val myGeneration = mutex.withLock { ++generation }
        val body = buildCallableBody(parsedRequest)
        val response = try {
            httpClient.postJson(endpoint, body)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return Result.failure(RoutingError(RoutingErrorCode.UNAVAILABLE, e.message ?: "free router unreachable"))
        }
        if (mutex.withLock { generation != myGeneration }) {
            return Result.failure(RoutingError(RoutingErrorCode.CANCELLED))
        }
        if (!response.isSuccessful) {
            return Result.failure(RoutingError(errorCodeFrom(response), response.body.take(500)))
        }
        val parsed = try {
            parseResponse(parsedRequest, response.body)
        } catch (e: RoutingError) {
            return Result.failure(e)
        } catch (e: Exception) {
            return Result.failure(RoutingError(RoutingErrorCode.INVALID_GEOMETRY, e.message ?: "invalid router response"))
        }
        val validated = try {
            RouteValidator.validate(parsedRequest, parsed.candidate)
        } catch (e: RoutingError) {
            return Result.failure(e)
        }
        if ((parsed.contentHash != null && parsed.contentHash != validated.contentHash) ||
            (parsed.requestHash != null && parsed.requestHash != validated.requestHash)
        ) {
            return Result.failure(RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "server hashes do not match local validation"))
        }
        return Result.success(validated)
    }

    override suspend fun cancel() {
        mutex.withLock { generation++ }
    }

    /** Firebase-Callable-Umschlag; der Inhalt ist exakt der serialisierte RouteRequestV1. */
    fun buildCallableBody(request: RouteRequestV1): String {
        val serialized = RoutingJson.encodeToString(RouteRequestV1.serializer(), request)
        return """{"data":$serialized}"""
    }

    data class ParsedResponse(
        val candidate: RouteCandidateV1,
        val contentHash: String? = null,
        val requestHash: String? = null
    )

    /**
     * Akzeptiert (a) Callable-Antwort `{"result":{"route":{ValidatedRouteV1}}}`,
     * (b) direkt `{"route": ...}` oder flaches ValidatedRouteV1-JSON,
     * (c) rohes BRouter-GeoJSON (FeatureCollection mit genau einem LineString).
     */
    fun parseResponse(request: RouteRequestV1, body: String): ParsedResponse {
        val element = try {
            RoutingJson.parseToJsonElement(body)
        } catch (e: Exception) {
            throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "malformed router response")
        }
        val obj = element as? JsonObject
            ?: throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "router response must be an object")
        val resultObj = obj["result"] as? JsonObject
        val routeElement: JsonElement? = resultObj?.get("route")
            ?: obj["route"]
            ?: obj.takeIf { "validationVersion" in it && "contentHash" in it }
        if (routeElement != null) {
            val validated = try {
                RoutingJson.decodeFromJsonElement(ValidatedRouteV1.serializer(), routeElement)
            } catch (e: Exception) {
                throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "invalid validated route: ${e.message}")
            }
            if (validated.requestId != request.requestId) {
                throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "route requestId mismatch")
            }
            return ParsedResponse(validated.candidate, validated.contentHash, validated.requestHash)
        }
        return ParsedResponse(parseGeoJsonTrack(request, obj))
    }

    private fun parseGeoJsonTrack(request: RouteRequestV1, root: JsonObject): RouteCandidateV1 {
        val type = (root["type"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val feature: JsonObject = when (type) {
            "FeatureCollection" -> {
                val features = root["features"] as? JsonArray
                    ?: throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "features missing")
                if (features.size != 1) {
                    throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "expected exactly one feature")
                }
                features[0] as? JsonObject
                    ?: throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "feature must be an object")
            }
            "Feature" -> root
            else -> throw RoutingError(RoutingErrorCode.NO_ROUTE, "router returned no Feature")
        }
        val geometry = feature["geometry"] as? JsonObject
            ?: throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "geometry missing")
        if ((geometry["type"] as? JsonPrimitive)?.content != "LineString") {
            throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "geometry must be LineString")
        }
        val coordinates = geometry["coordinates"] as? JsonArray
            ?: throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "coordinates missing")
        if (coordinates.size !in 2..RoutingLimits.MAX_POINTS) {
            throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "geometry point count ${coordinates.size} invalid")
        }
        val points = coordinates.map { item ->
            val pair = item as? JsonArray
                ?: throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "coordinate must be [lng, lat]")
            if (pair.size !in 2..3) {
                throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "coordinate must have 2..3 numbers")
            }
            val numbers = pair.map { coordinateValue ->
                (coordinateValue as? JsonPrimitive)?.doubleOrNull
                    ?: throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "coordinate is not numeric")
            }
            if (numbers.any { !it.isFinite() }) {
                throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "coordinate is not finite")
            }
            try {
                // GeoJSON: [lng, lat]
                Coordinate(lat = numbers[1], lng = numbers[0])
            } catch (e: IllegalArgumentException) {
                throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "coordinate out of range")
            }
        }
        val properties = feature["properties"] as? JsonObject
        // Wie TS parseBRouterTrack: track-length ist Pflicht; keine geschätzte Ersatzdistanz.
        val distanceMetric = metric(properties?.get("track-length"), "brouter:track-length")
            ?: throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "track-length missing or invalid")
        if ((distanceMetric.value ?: 0.0) <= 0.0) {
            throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "track-length must be positive")
        }
        val metrics = RouteMetricsV1(
            distanceM = distanceMetric,
            ascentM = metric(properties?.get("filtered ascend"), "brouter:filtered-ascend")
                ?: MetricV1(null, MetricQuality.UNKNOWN),
            durationS = metric(properties?.get("total-time"), "brouter:total-time")
                ?: MetricV1(null, MetricQuality.UNKNOWN),
            // BRouter total-energy ist keine validierte Akkuverbrauchsmessung.
            energyWh = MetricV1(null, MetricQuality.UNKNOWN)
        )
        return RouteCandidateV1(
            version = 1,
            id = "${request.requestId}:alternative-0",
            requestId = request.requestId,
            execution = ExecutionMode.ONLINE,
            geometry = points,
            metrics = metrics,
            maneuvers = emptyList(),
            provenance = RouteProvenance(Engine.BROUTER, engineVersion, dataVersion, "trekking"),
            criteriaFindings = emptyList()
        )
    }

    private fun metric(value: JsonElement?, source: String): MetricV1? {
        val primitive = value as? JsonPrimitive ?: return null
        val parsed = if (primitive.isString) primitive.content.toDoubleOrNull() else primitive.doubleOrNull
        return if (parsed != null && parsed.isFinite() && parsed >= 0.0) {
            MetricV1(parsed, MetricQuality.KNOWN, source)
        } else null
    }

    /** Spiegelt assertFreeRequestBoundary aus functions/src/routing/freeRoute.ts. */
    private fun personalizedFreeBoundary(request: RouteRequestV1): RoutingError? {
        val criteria = request.criteria
        val profile = request.profile
        val weights = criteria.weights
        if (request.interests.isNotEmpty() ||
            criteria.hard.isNotEmpty() ||
            criteria.surfacePreference != SurfacePreference.ANY ||
            criteria.wishes.isNotEmpty() ||
            weights.asphalt != 0.0 ||
            weights.nature != 0.0 ||
            weights.flat !in setOf(0.0, 1.0) ||
            profile.batteryPercent != null ||
            profile.batteryCapacityWh != null
        ) {
            return RoutingError(RoutingErrorCode.PREMIUM_REQUIRED, "Personalisierte Kriterien sind Premiumfunktionen.")
        }
        return null
    }

    private fun errorCodeFrom(response: HttpResponse): RoutingErrorCode {
        val callableCode = try {
            val obj = RoutingJson.parseToJsonElement(response.body) as? JsonObject
            val details = (obj?.get("error") as? JsonObject)?.get("details") as? JsonObject
            (details?.get("routingCode") as? JsonPrimitive)?.content
        } catch (_: Exception) {
            null
        }
        if (callableCode != null) {
            RoutingErrorCode.entries.firstOrNull { it.name == callableCode }?.let { return it }
        }
        return when (response.statusCode) {
            400 -> RoutingErrorCode.INVALID_REQUEST
            404 -> RoutingErrorCode.OUTSIDE_COVERAGE
            429 -> RoutingErrorCode.RATE_LIMITED
            in 500..599 -> RoutingErrorCode.UNAVAILABLE
            else -> RoutingErrorCode.UNAVAILABLE
        }
    }
}

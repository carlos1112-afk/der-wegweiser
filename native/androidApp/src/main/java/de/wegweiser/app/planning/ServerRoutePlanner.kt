package de.wegweiser.app.planning

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.CriteriaV1
import der.wegweiser.georouter.contracts.CriteriaWeightsV1
import der.wegweiser.georouter.contracts.LocationSource
import der.wegweiser.georouter.contracts.PlanningMode
import der.wegweiser.georouter.contracts.ProfileSnapshotV1
import der.wegweiser.georouter.contracts.RouteCandidateV1
import der.wegweiser.georouter.contracts.RouteLocation
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.RoutingCapabilitiesV1
import der.wegweiser.georouter.contracts.RoutingJson
import der.wegweiser.georouter.contracts.SurfacePreference
import der.wegweiser.georouter.contracts.RoutingError
import der.wegweiser.georouter.contracts.RoutingErrorCode
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.platform.HttpClient
import der.wegweiser.georouter.planning.RouteCoordinator
import der.wegweiser.georouter.planning.RoutePlanner
import der.wegweiser.georouter.validation.RouteValidator
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** B2/B3: Online-Planner gegen den eigenen Ktor-Server (/v1/route/plan, georouter-Vertrag). */
object GeoRequests {
    fun destination(originLat: Double, originLon: Double, destLat: Double, destLon: Double, nowMs: Long, id: String) =
        RouteRequestV1.Destination(
            version = 1,
            requestId = id,
            planning = PlanningMode.STANDARD,
            start = RouteLocation(
                lat = originLat, lng = originLon, source = LocationSource.MANUAL,
                observedAt = nowMs, accuracyM = null, confirmed = true,
            ),
            destination = Coordinate(destLat, destLon),
            mandatoryStops = emptyList(),
            interests = emptyList(),
            criteria = CriteriaV1(
                hard = emptyList(),
                surfacePreference = SurfacePreference.ANY,
                wishes = "",
                weights = CriteriaWeightsV1(asphalt = 0.5, nature = 0.5, flat = 0.5),
            ),
            profile = ProfileSnapshotV1(
                bike = "bicycle", batteryPercent = null, batteryCapacityWh = null,
                confirmedAt = nowMs, consentVersion = "v1",
            ),
        )
}

/** BRouter/Valhalla-fähige Online-Engine via Ktor-Server. */
class ServerRoutePlanner(
    private val http: HttpClient,
    private val baseUrl: String,
    override val capabilities: RoutingCapabilitiesV1,
) : RoutePlanner {

    override suspend fun isAvailable(): Boolean = true

    override suspend fun plan(request: RouteRequestV1): Result<ValidatedRouteV1> {
        if (request !is RouteRequestV1.Destination) {
            return Result.failure(IllegalArgumentException("only destination supported"))
        }
        val body = RoutingJson.encodeToString(RouteRequestV1.serializer(), request)
        return try {
            val response = http.postJson(baseUrl.trimEnd('/') + "/v1/route/plan", body)
            if (!response.isSuccessful) {
                Result.failure(RoutingError(serverErrorCode(response.statusCode, response.body), "server http ${response.statusCode}"))
            } else {
                val root = RoutingJson.parseToJsonElement(response.body).jsonObject
                val ok = root["ok"]?.let { it.jsonPrimitive.booleanOrNull == true } == true
                val routes = root["routes"]?.jsonArray
                if (!ok || routes == null || routes.isEmpty()) {
                    Result.failure(RoutingError(serverErrorCode(response.statusCode, response.body), "no route"))
                } else {
                    val decoded = RoutingJson.decodeFromJsonElement(ValidatedRouteV1.serializer(), routes[0])
                    // Lokal revalidieren (Registry + Hash), nie blind übernehmen.
                    val revalidated = RouteValidator.validate(request, decoded.candidate)
                    if (revalidated.contentHash != decoded.contentHash || revalidated.requestHash != decoded.requestHash) {
                        Result.failure(RoutingError(RoutingErrorCode.ROUTE_INVALID, "server hash mismatch"))
                    } else {
                        Result.success(revalidated)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: RoutingError) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(IllegalStateException("server unreachable: ${e.message}"))
        }
    }

    override suspend fun cancel() { /* Server-Requests sind kurz; kein lokaler Job. */ }
}

/**
 * Der Server hat geantwortet, aber ohne Route. UNAVAILABLE bleibt echten Verbindungsfehlern
 * vorbehalten, damit niemand eine richtige Server-Adresse verstellt.
 */
internal fun serverErrorCode(status: Int, body: String): RoutingErrorCode = when {
    status == 400 -> RoutingErrorCode.INVALID_REQUEST
    status == 429 -> RoutingErrorCode.RATE_LIMITED
    // RouteValidator: Start oder Ziel rastet weiter als erlaubt vom nächsten Weg ein.
    " snap " in body -> RoutingErrorCode.ENDPOINT_MISMATCH
    else -> RoutingErrorCode.ROUTE_INVALID
}

/** Coordinator-Factory: Free = Online-Server; Premium/Offline deaktiviert (fail-closed). */
fun onlineCoordinator(http: HttpClient, baseUrl: String): RouteCoordinator {
    val capabilities = RoutingCapabilitiesV1(
        version = 1,
        coverage = emptyList(),
        profiles = listOf("bicycle"),
        hardCriteria = emptyList(),
        localEngine = null,
        priceVersion = "none",
        freeEnabled = true,
        premiumEnabled = false,
        offlineEnabled = false,
    )
    return RouteCoordinator(capabilities, ServerRoutePlanner(http, baseUrl, capabilities), null, null)
}
package de.wegweiser.server.routes

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import de.wegweiser.server.routing.GeoRouterPlanning
import de.wegweiser.server.routing.GeoRoutingService
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable

@Serializable
data class PlanRouteBody(
    val originLat: Double,
    val originLon: Double,
    val destinationLat: Double,
    val destinationLon: Double,
    val profileId: String = "bicycle",
    val preferTurnByTurn: Boolean = true,
    val via: List<ViaPoint> = emptyList(),
)

@Serializable
data class ViaPoint(val lat: Double, val lon: Double)

@Serializable
data class PlanRouteResponse(
    val ok: Boolean,
    val routes: List<ValidatedRouteV1> = emptyList(),
    val errorCode: String? = null,
    val errorMessage: String? = null,
)

/** A3.4: Plant über georouter (RouteValidator, gehashte Route). via-Zwischenpunkte noch nicht unterstützt (fail-closed). */
fun Route.routingRoutes(routing: GeoRoutingService) {
    post("/v1/route/plan") {
        val body = runCatching { call.receive<PlanRouteBody>() }.getOrElse {
            call.respond(HttpStatusCode.BadRequest, PlanRouteResponse(ok = false, errorCode = "bad_request", errorMessage = "invalid JSON body"))
            return@post
        }
        val origin = runCatching { Coordinate(body.originLat, body.originLon) }.getOrElse {
            call.respond(HttpStatusCode.BadRequest, PlanRouteResponse(ok = false, errorCode = "invalid_origin", errorMessage = it.message))
            return@post
        }
        val destination = runCatching { Coordinate(body.destinationLat, body.destinationLon) }.getOrElse {
            call.respond(HttpStatusCode.BadRequest, PlanRouteResponse(ok = false, errorCode = "invalid_destination", errorMessage = it.message))
            return@post
        }
        val via = body.via.mapNotNull { runCatching { Coordinate(it.lat, it.lon) }.getOrNull() }
        if (via.size != body.via.size) {
            call.respond(HttpStatusCode.BadRequest, PlanRouteResponse(ok = false, errorCode = "invalid_via", errorMessage = "via point out of range"))
            return@post
        }
        val now = System.currentTimeMillis()
        val request = GeoRouterPlanning.buildDestinationRequest(
            requestId = "srv-" + now,
            originLat = origin.lat,
            originLon = origin.lng,
            destinationLat = destination.lat,
            destinationLon = destination.lng,
            nowEpochMs = now,
            mandatoryStops = via,
        )
        val result = routing.plan(request)
        result.fold(
            onSuccess = { route -> call.respond(HttpStatusCode.OK, PlanRouteResponse(ok = true, routes = listOf(route))) },
            onFailure = { e ->
                val message = e.message ?: "routing_failed"
                val code = message.substringBefore(':').trim()
                call.respond(
                    HttpStatusCode.ServiceUnavailable,
                    PlanRouteResponse(ok = false, errorCode = code.ifBlank { "routing_failed" }, errorMessage = message),
                )
            },
        )
    }
}
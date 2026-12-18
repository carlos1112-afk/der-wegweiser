package de.wegweiser.server.routes

import de.wegweiser.core.data.RoutingEngineResult
import de.wegweiser.core.geo.GeoPoint
import de.wegweiser.core.routing.RoutePlanRequestV1
import de.wegweiser.core.routing.ValidatedRouteV1
import de.wegweiser.server.routing.RoutingService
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

fun Route.routingRoutes(routing: RoutingService) {
    post("/v1/route/plan") {
        val body = runCatching { call.receive<PlanRouteBody>() }.getOrElse {
            call.respond(
                HttpStatusCode.BadRequest,
                PlanRouteResponse(ok = false, errorCode = "bad_request", errorMessage = "invalid JSON body"),
            )
            return@post
        }
        val origin = runCatching { GeoPoint(body.originLat, body.originLon) }.getOrElse {
            call.respond(
                HttpStatusCode.BadRequest,
                PlanRouteResponse(ok = false, errorCode = "invalid_origin", errorMessage = it.message),
            )
            return@post
        }
        val destination = runCatching { GeoPoint(body.destinationLat, body.destinationLon) }.getOrElse {
            call.respond(
                HttpStatusCode.BadRequest,
                PlanRouteResponse(ok = false, errorCode = "invalid_destination", errorMessage = it.message),
            )
            return@post
        }
        val via = body.via.mapNotNull { runCatching { GeoPoint(it.lat, it.lon) }.getOrNull() }
        if (via.size != body.via.size) {
            call.respond(
                HttpStatusCode.BadRequest,
                PlanRouteResponse(ok = false, errorCode = "invalid_via", errorMessage = "via point out of range"),
            )
            return@post
        }
        val request = RoutePlanRequestV1(
            origin = origin,
            destination = destination,
            via = via,
            profileId = body.profileId,
            preferTurnByTurn = body.preferTurnByTurn,
        )
        when (val result = routing.plan(request)) {
            is RoutingEngineResult.Success -> call.respond(
                HttpStatusCode.OK,
                PlanRouteResponse(ok = true, routes = result.routes),
            )
            is RoutingEngineResult.Failure -> call.respond(
                HttpStatusCode.ServiceUnavailable,
                PlanRouteResponse(
                    ok = false,
                    errorCode = result.code,
                    errorMessage = result.message,
                ),
            )
        }
    }
}

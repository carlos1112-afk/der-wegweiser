package de.wegweiser.server.routes

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.RoutingJson
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import de.wegweiser.server.routing.GeoRouterPlanning
import de.wegweiser.server.routing.GeoRoutingService
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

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

private val routeBodyJson = Json { ignoreUnknownKeys = true }

/** A3.4: Plant über georouter (RouteValidator, gehashte Route). Via-Zwischenpunkte bleiben mandatoryStops. */
fun Route.routingRoutes(routing: GeoRoutingService) {
    post("/v1/route/plan") {
        val root = runCatching { routeBodyJson.parseToJsonElement(call.receiveText()).jsonObject }.getOrElse {
            call.respond(HttpStatusCode.BadRequest, PlanRouteResponse(ok = false, errorCode = "bad_request", errorMessage = "invalid JSON body"))
            return@post
        }
        val request: RouteRequestV1 = if (root["kind"]?.jsonPrimitive?.contentOrNull == "destination") {
            runCatching { RoutingJson.decodeFromJsonElement(RouteRequestV1.serializer(), root) }.getOrElse {
                call.respond(HttpStatusCode.BadRequest, PlanRouteResponse(ok = false, errorCode = "bad_request", errorMessage = "invalid route request"))
                return@post
            }
        } else {
            val body = runCatching { routeBodyJson.decodeFromJsonElement(PlanRouteBody.serializer(), root) }.getOrElse {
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
            GeoRouterPlanning.buildDestinationRequest(
                requestId = "srv-" + now,
                originLat = origin.lat,
                originLon = origin.lng,
                destinationLat = destination.lat,
                destinationLon = destination.lng,
                nowEpochMs = now,
                mandatoryStops = via,
            )
        }
        if (request !is RouteRequestV1.Destination) {
            call.respond(HttpStatusCode.BadRequest, PlanRouteResponse(ok = false, errorCode = "unsupported_request", errorMessage = "only destination requests are supported"))
            return@post
        }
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
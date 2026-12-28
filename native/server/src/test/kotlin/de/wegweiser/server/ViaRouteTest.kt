package de.wegweiser.server

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.RoutingJson
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.geometry.Distance
import de.wegweiser.server.routing.GeoRouterPlanning
import de.wegweiser.server.routing.GeoRoutingService
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import de.wegweiser.server.routes.routingRoutes
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/** via-Lücke: Zwischenpunkte werden akzeptiert und als mandatoryStops weitergegeben. */
class ViaRouteTest {
    private suspend fun fixtureRoute(request: RouteRequestV1 = GeoRouterPlanning.buildDestinationRequest("via-req", 52.52, 13.40, 52.53, 13.41, 1_000L)): ValidatedRouteV1 {
        val geom = listOf(Coordinate(52.52, 13.40), Coordinate(52.53, 13.41))
        val cand = GeoRouterPlanning.valhallaCandidate(
            requestId = request.requestId, id = "r", geometry = geom,
            distanceMeters = Distance.cumulative(geom).last(), durationSeconds = 100.0,
            maneuvers = emptyList(), engineVersion = "t", profile = "bicycle",
        )
        return GeoRouterPlanning.validate(request, cand)
    }

    @Test
    fun viaIsAcceptedAndForwarded() = testApplication {
        val route = fixtureRoute()
        val engine: suspend (RouteRequestV1) -> Result<ValidatedRouteV1> = { _ -> Result.success(route) }
        application {
            install(ContentNegotiation) { json() }
            routing { routingRoutes(GeoRoutingService(listOf("e" to engine))) }
        }
        val response = client.post("/v1/route/plan") {
            contentType(ContentType.Application.Json)
            setBody("""{"originLat":52.52,"originLon":13.40,"destinationLat":52.53,"destinationLon":13.41,"via":[{"lat":52.525,"lon":13.405}]}""")
        }
        assertEquals(HttpStatusCode.OK, response.status)
        assertTrue(response.bodyAsText().replace(" ", "").contains("\"ok\":true"), response.bodyAsText())
    }

    @Test
    fun canonicalRequestIsForwardedVerbatim() = testApplication {
        val request = GeoRouterPlanning.buildDestinationRequest(
            "canonical-req", 52.52, 13.40, 52.53, 13.41, 1_234L,
            mandatoryStops = listOf(Coordinate(52.525, 13.405)),
        )
        val route = fixtureRoute(request)
        var captured: RouteRequestV1? = null
        val engine: suspend (RouteRequestV1) -> Result<ValidatedRouteV1> = { req ->
            captured = req
            Result.success(route)
        }
        application {
            install(ContentNegotiation) { json() }
            routing { routingRoutes(GeoRoutingService(listOf("e" to engine))) }
        }
        val response = client.post("/v1/route/plan") {
            contentType(ContentType.Application.Json)
            setBody(RoutingJson.encodeToString(RouteRequestV1.serializer(), request))
        }
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(request, captured)
        val root = RoutingJson.parseToJsonElement(response.bodyAsText()).jsonObject
        val returned = RoutingJson.decodeFromJsonElement(
            ValidatedRouteV1.serializer(),
            root.getValue("routes").jsonArray.single(),
        )
        assertEquals(request.requestId, returned.requestId)
        assertEquals(route.requestHash, returned.requestHash)
    }

    @Test
    fun invalidViaIs400() = testApplication {
        val route = fixtureRoute()
        val engine: suspend (RouteRequestV1) -> Result<ValidatedRouteV1> = { _ -> Result.success(route) }
        application {
            install(ContentNegotiation) { json() }
            routing { routingRoutes(GeoRoutingService(listOf("e" to engine))) }
        }
        val response = client.post("/v1/route/plan") {
            contentType(ContentType.Application.Json)
            setBody("""{"originLat":52.52,"originLon":13.40,"destinationLat":52.53,"destinationLon":13.41,"via":[{"lat":999.0,"lon":13.405}]}""")
        }
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue(response.bodyAsText().contains("invalid_via"), response.bodyAsText())
    }
}
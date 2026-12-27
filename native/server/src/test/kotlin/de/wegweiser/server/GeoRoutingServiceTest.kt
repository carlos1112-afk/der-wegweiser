package de.wegweiser.server

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.geometry.Distance
import de.wegweiser.server.routing.GeoRouterPlanning
import de.wegweiser.server.routing.GeoRoutingService
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A3.3: Fan-out Valhalla->BRouter, beide Fehler -> all_engines_failed, keine Engines -> no_engines. */
class GeoRoutingServiceTest {
    private suspend fun fixtureRoute(): ValidatedRouteV1 {
        val req = GeoRouterPlanning.buildDestinationRequest(
            "svc-1", 52.52, 13.40, 52.53, 13.41, 1_000L,
        )
        val geom = listOf(Coordinate(52.52, 13.40), Coordinate(52.53, 13.41))
        val cand = GeoRouterPlanning.valhallaCandidate(
            requestId = "svc-1", id = "r", geometry = geom,
            distanceMeters = Distance.cumulative(geom).last(), durationSeconds = 120.0,
            maneuvers = emptyList(), engineVersion = "test", profile = "bicycle",
        )
        return GeoRouterPlanning.validate(req, cand)
    }

    @Test
    fun fallsBackToSecondEngine() = runBlocking {
        val route = fixtureRoute()
        val service = GeoRoutingService(
            listOf(
                "valhalla" to { _ -> Result.failure<ValidatedRouteV1>(IllegalStateException("v_down")) },
                "brouter" to { _ -> Result.success(route) },
            ),
        )
        val result = service.plan(GeoRouterPlanning.buildDestinationRequest("svc-1", 52.52, 13.40, 52.53, 13.41, 1_000L))
        assertIs<Result<ValidatedRouteV1>>(result)
        assertTrue(result.isSuccess)
    }

    @Test
    fun allEnginesFailIsClosed() = runBlocking {
        val service = GeoRoutingService(
            listOf(
                "valhalla" to { _ -> Result.failure<ValidatedRouteV1>(IllegalStateException("v_down")) },
                "brouter" to { _ -> Result.failure<ValidatedRouteV1>(IllegalStateException("b_down")) },
            ),
        )
        val result = service.plan(GeoRouterPlanning.buildDestinationRequest("svc-2", 52.52, 13.40, 52.53, 13.41, 1_000L))
        assertTrue(result.isFailure)
        val msg = result.exceptionOrNull()?.message ?: ""
        assertTrue(msg.startsWith("all_engines_failed") && msg.contains("v_down") && msg.contains("b_down"), msg)
    }

    @Test
    fun noEnginesIsClosed() = runBlocking {
        val result = GeoRoutingService(emptyList()).plan(
            GeoRouterPlanning.buildDestinationRequest("svc-3", 52.52, 13.40, 52.53, 13.41, 1_000L),
        )
        assertEquals("no_engines", result.exceptionOrNull()?.message)
    }
}
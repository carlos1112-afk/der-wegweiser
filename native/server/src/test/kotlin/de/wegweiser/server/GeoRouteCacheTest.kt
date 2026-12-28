package de.wegweiser.server

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.geometry.Distance
import de.wegweiser.server.routing.GeoRouteCache
import de.wegweiser.server.routing.GeoRouterPlanning
import de.wegweiser.server.routing.GeoRoutingService
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A3.5: georouter-Cache trifft ohne erneuten Engine-Aufruf; TTL lässt Einträge ablaufen. */
class GeoRouteCacheTest {
    private suspend fun fixtureRoute(): ValidatedRouteV1 {
        val req = GeoRouterPlanning.buildDestinationRequest("c-1", 52.52, 13.40, 52.53, 13.41, 1_000L)
        val geom = listOf(Coordinate(52.52, 13.40), Coordinate(52.53, 13.41))
        val cand = GeoRouterPlanning.valhallaCandidate(
            requestId = "c-1", id = "r", geometry = geom,
            distanceMeters = Distance.cumulative(geom).last(), durationSeconds = 60.0,
            maneuvers = emptyList(), engineVersion = "t", profile = "bicycle",
        )
        return GeoRouterPlanning.validate(req, cand)
    }

    @Test
    fun cacheHitAvoidsSecondEngineCall() = runBlocking {
        val route = fixtureRoute()
        var calls = 0
        val engine: suspend (RouteRequestV1) -> Result<ValidatedRouteV1> = { _ ->
            calls++
            Result.success(route)
        }
        val service = GeoRoutingService(listOf("engine" to engine))
        val req = GeoRouterPlanning.buildDestinationRequest("k", 52.52, 13.40, 52.53, 13.41, 1_000L)
        assertTrue(service.plan(req).isSuccess)
        assertTrue(service.plan(req).isSuccess)
        assertEquals(1, calls, "second identical plan must hit the cache")
        assertEquals(1, service.cacheSize())
    }

    @Test
    fun differentRequestIdDoesNotReuseCachedRoute() = runBlocking {
        val route = fixtureRoute()
        var calls = 0
        val engine: suspend (RouteRequestV1) -> Result<ValidatedRouteV1> = { _ ->
            calls++
            Result.success(route)
        }
        val service = GeoRoutingService(listOf("engine" to engine))
        val first = GeoRouterPlanning.buildDestinationRequest("k-1", 52.52, 13.40, 52.53, 13.41, 1_000L)
        val second = GeoRouterPlanning.buildDestinationRequest("k-2", 52.52, 13.40, 52.53, 13.41, 1_000L)
        assertTrue(service.plan(first).isSuccess)
        assertTrue(service.plan(second).isSuccess)
        assertEquals(2, calls, "a new requestId must not reuse a route bound to the old request")
    }

    @Test
    fun entryExpiresAfterTtl() = runBlocking {
        var now = 0L
        val cache = GeoRouteCache(ttlMillis = 1_000, now = { now })
        val route = fixtureRoute()
        cache.put("x", route)
        now = 500
        assertTrue(cache.get("x") != null)
        now = 1_500
        assertNull(cache.get("x"))
        assertEquals(0, cache.size())
    }
}
package de.wegweiser.core.routing

import de.wegweiser.core.geo.GeoPoint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RouteCacheTtlTest {
    private val a = GeoPoint(52.52, 13.40)
    private val b = GeoPoint(52.53, 13.41)
    private val req = RoutePlanRequestV1(a, b, profileId = "bicycle")

    private fun route(): ValidatedRouteV1 {
        val candidate = RouteCandidateV1(
            id = "c", geometry = listOf(a, b),
            maneuvers = listOf(Maneuver(0, "go", a)),
            metrics = RouteMetricsFactory.fromGeometry(listOf(a, b), source = "t"),
            engineId = "t", engineVersion = "1", profileId = "bicycle",
            guidanceCapability = GuidanceCapability.turn_by_turn, kind = RouteKind.free,
        )
        return ValidatedRouteV1(candidate, "r", "h", "v", 1L)
    }

    @Test
    fun entryExpiresAfterTtl() {
        var now = 0L
        val cache = RouteCache(ttlMillis = 1_000, now = { now })
        val key = RouteCache.keyFor(req)
        cache.put(key, route())
        assertEquals(1, cache.size())
        now = 500
        assertEquals("c", cache.get(key)?.candidate?.id)
        now = 1_500
        assertNull(cache.get(key))
        assertEquals(0, cache.size())
    }

    @Test
    fun refreshResetsTtl() {
        var now = 0L
        val cache = RouteCache(ttlMillis = 1_000, now = { now })
        val key = RouteCache.keyFor(req)
        cache.put(key, route())
        now = 800
        cache.put(key, route()) // refresh
        now = 1_500
        assertEquals("c", cache.get(key)?.candidate?.id)
    }
}

package de.wegweiser.server

import de.wegweiser.core.data.RoutingEngineResult
import de.wegweiser.core.geo.GeoPoint
import de.wegweiser.core.geo.MetricQuality
import de.wegweiser.core.routing.GuidanceCapability
import de.wegweiser.core.routing.RoutePlanRequestV1
import de.wegweiser.server.routing.ValhallaAdapter
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class LiveValhallaFixtureTest {
    @Test
    fun parsesCapturedPublicValhallaResponse() {
        val json = checkNotNull(
            javaClass.getResource("/valhalla-live-2026-12-16.json")?.readText(),
        ) { "missing captured valhalla response" }
        val adapter = ValhallaAdapter(HttpClient(MockEngine { respond("") }), "http://unused")
        val result = adapter.parseAndValidate(
            RoutePlanRequestV1(
                origin = GeoPoint(52.52, 13.40),
                destination = GeoPoint(52.53, 13.41),
                profileId = "bicycle",
                preferTurnByTurn = true,
            ),
            json,
        )
        val ok = assertIs<RoutingEngineResult.Success>(result)
        val route = ok.routes.single().candidate
        assertEquals("valhalla", route.engineId)
        assertEquals(GuidanceCapability.turn_by_turn, route.guidanceCapability)
        assertTrue(route.geometry.size >= 2)
        assertTrue(route.maneuvers.isNotEmpty())
        assertEquals(MetricQuality.unknown, route.metrics.energyWh.quality)
        assertTrue(route.metrics.distanceMeters.value != null && route.metrics.distanceMeters.value!! > 0.0)
    }
}

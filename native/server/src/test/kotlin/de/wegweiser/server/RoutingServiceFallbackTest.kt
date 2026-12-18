package de.wegweiser.server

import de.wegweiser.core.data.RoutingEnginePort
import de.wegweiser.core.data.RoutingEngineResult
import de.wegweiser.core.geo.GeoPoint
import de.wegweiser.core.routing.GuidanceCapability
import de.wegweiser.core.routing.Maneuver
import de.wegweiser.core.routing.RouteCandidateV1
import de.wegweiser.core.routing.RouteKind
import de.wegweiser.core.routing.RouteMetricsFactory
import de.wegweiser.core.routing.RoutePlanRequestV1
import de.wegweiser.core.routing.ValidatedRouteV1
import de.wegweiser.server.routing.RoutingService
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A9: Mehr-Engine-Fallback (Valhalla fail -> BRouter success), beide fail, keine Engines. */
class RoutingServiceFallbackTest {
    private val a = GeoPoint(52.5200, 13.4050)
    private val b = GeoPoint(52.5300, 13.4150)
    private val req = RoutePlanRequestV1(a, b, profileId = "bicycle")

    private fun route(id: String): ValidatedRouteV1 {
        val candidate = RouteCandidateV1(
            id = id,
            geometry = listOf(a, b),
            maneuvers = listOf(Maneuver(0, "go", a)),
            metrics = RouteMetricsFactory.fromGeometry(listOf(a, b), source = "test"),
            engineId = "test",
            engineVersion = "1",
            profileId = "bicycle",
            guidanceCapability = GuidanceCapability.turn_by_turn,
            kind = RouteKind.free,
        )
        return ValidatedRouteV1(candidate, requestId = "r", contentHash = "h", validationVersion = "v", validatedAtEpochMs = 1L)
    }

    private class FailEngine(private val code: String) : RoutingEnginePort {
        override suspend fun plan(request: RoutePlanRequestV1): RoutingEngineResult =
            RoutingEngineResult.Failure(code, "failed")
    }

    private class OkEngine(private val r: ValidatedRouteV1) : RoutingEnginePort {
        override suspend fun plan(request: RoutePlanRequestV1): RoutingEngineResult =
            RoutingEngineResult.Success(listOf(r))
    }

    @Test
    fun fallsBackToSecondEngine() = runBlocking {
        val service = RoutingService(listOf("valhalla" to FailEngine("valhalla_down"), "brouter" to OkEngine(route("ok"))))
        val result = service.plan(req)
        val success = assertIs<RoutingEngineResult.Success>(result)
        assertEquals("ok", success.routes.first().candidate.id)
    }

    @Test
    fun allEnginesFailAggregatesCodes() = runBlocking {
        val service = RoutingService(listOf("valhalla" to FailEngine("v_down"), "brouter" to FailEngine("b_down")))
        val result = service.plan(req)
        val failure = assertIs<RoutingEngineResult.Failure>(result)
        assertEquals("all_engines_failed", failure.code)
        assertTrue(failure.message.contains("v_down") && failure.message.contains("b_down"), failure.message)
    }

    @Test
    fun noEnginesFailsClosed() = runBlocking {
        val result = RoutingService(emptyList()).plan(req)
        val failure = assertIs<RoutingEngineResult.Failure>(result)
        assertEquals("no_engines", failure.code)
    }
}
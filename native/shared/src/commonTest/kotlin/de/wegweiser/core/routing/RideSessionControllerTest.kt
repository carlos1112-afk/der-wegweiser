package de.wegweiser.core.routing

import de.wegweiser.core.device.LocationFix
import de.wegweiser.core.geo.GeoPoint
import de.wegweiser.core.geo.MetricValue
import de.wegweiser.core.ui.RideHudState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RideSessionControllerTest {
    private val a = GeoPoint(52.5200, 13.4050)
    private val b = GeoPoint(52.5300, 13.4150)
    private val c = GeoPoint(52.5400, 13.4250)

    private fun fix(p: GeoPoint, ts: Long = 1L) =
        LocationFix(p, MetricValue.known(5.0, "m", "gps"), ts, "fused")

    private fun route(): ValidatedRouteV1 {
        val candidate = RouteCandidateV1(
            id = "c", geometry = listOf(a, b, c), maneuvers = listOf(Maneuver(0, "go", a)),
            metrics = RouteMetricsFactory.fromGeometry(listOf(a, b, c), source = "t"),
            engineId = "t", engineVersion = "1", profileId = "bicycle",
            guidanceCapability = GuidanceCapability.turn_by_turn, kind = RouteKind.free,
        )
        return ValidatedRouteV1(candidate, "r", "h", "v", 1L)
    }

    @Test
    fun idleInitially() {
        val ctl = RideSessionController()
        assertEquals(RideHudState.idle, ctl.hudState())
        assertFalse(ctl.hasFix)
    }

    @Test
    fun startedWithoutFixWaits() {
        val ctl = RideSessionController()
        ctl.start()
        assertEquals(RideHudState.waiting_for_fix, ctl.hudState())
    }

    @Test
    fun fixMakesNavigating() {
        val ctl = RideSessionController()
        ctl.start()
        ctl.onFix(fix(a))
        assertEquals(RideHudState.navigating, ctl.hudState())
        assertTrue(ctl.hasFix)
    }

    @Test
    fun fixOnRouteComputesRemaining() {
        val ctl = RideSessionController()
        ctl.start(route())
        ctl.onFix(fix(a, 1L), 1L)
        assertTrue(ctl.remainingDistanceMeters().value != null, "remaining must be computed, not invented")
        assertFalse(ctl.offRoute)
    }

    @Test
    fun farFixIsOffRoute() {
        val ctl = RideSessionController()
        ctl.start(route())
        ctl.onFix(fix(GeoPoint(52.60, 13.50), 2L), 2L)
        assertTrue(ctl.offRoute)
    }

    @Test
    fun stopResets() {
        val ctl = RideSessionController()
        ctl.start()
        ctl.onFix(fix(a))
        ctl.stop()
        assertEquals(RideHudState.idle, ctl.hudState())
        assertNull(ctl.session)
    }

    @Test
    fun zoomStaysInBounds() {
        val ctl = RideSessionController()
        repeat(50) { ctl.zoomIn() }
        assertTrue(ctl.zoomLevel <= RideSessionController.MAX_ZOOM)
        repeat(50) { ctl.zoomOut() }
        assertTrue(ctl.zoomLevel >= RideSessionController.MIN_ZOOM)
    }
}
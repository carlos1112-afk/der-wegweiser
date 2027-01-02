package de.wegweiser.app

import de.wegweiser.app.planning.RideHint
import de.wegweiser.app.planning.connectorGeoJson
import de.wegweiser.app.planning.rideHint
import de.wegweiser.app.planning.serverErrorCode
import de.wegweiser.app.planning.spoken
import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.ManeuverAction
import der.wegweiser.georouter.contracts.ManeuverV1
import der.wegweiser.georouter.contracts.RoutingErrorCode
import der.wegweiser.georouter.navigation.NavigationStatus
import der.wegweiser.georouter.navigation.ProgressState
import der.wegweiser.georouter.navigation.TurnAhead
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class RidePresentationTest {
    private val turn = ManeuverV1(1, 500.0, ManeuverAction.TURN_LEFT, "Links abbiegen")

    private fun state(status: NavigationStatus, next: ManeuverV1? = turn, offM: Double? = 4.0) =
        ProgressState(status, 320.0, offM, false, next, next?.let { 180.0 })

    @Test
    fun showsDistanceFromEngineNotFromRouteStart() {
        assertEquals(RideHint.Turn(ManeuverAction.TURN_LEFT, "Links abbiegen", 180.0, atM = 500.0), rideHint(state(NavigationStatus.ON_ROUTE), false))
    }

    @Test
    fun nextTurnWithSameTextIsAnotherTurn() {
        val later = turn.copy(distanceAlongM = 900.0)
        assertNotEquals(rideHint(state(NavigationStatus.ON_ROUTE), false), rideHint(state(NavigationStatus.ON_ROUTE, later), false))
    }

    @Test
    fun turnBehindStraightOnIsSpokenInTime() {
        val straight = ManeuverV1(1, 500.0, ManeuverAction.STRAIGHT, "Weiter")
        val progress = state(NavigationStatus.ON_ROUTE, straight).copy(turnsAhead = listOf(TurnAhead(turn.copy(distanceAlongM = 512.0), 192.0)))
        val shown = rideHint(progress, false)
        assertEquals("Weiter", (shown as RideHint.Turn).instruction)
        assertEquals(RideHint.Turn(ManeuverAction.TURN_LEFT, "Links abbiegen", 192.0, 512.0), shown.spoken(progress))
        assertEquals(RideHint.Follow, shown.spoken(progress.copy(turnsAhead = emptyList())))
        assertEquals(RideHint.OffRoute(9.0), RideHint.OffRoute(9.0).spoken(progress))
    }

    @Test
    fun onlyACloseTurnIsNamedTogetherWithTheNext() {
        val then = { action: ManeuverAction, inM: Double ->
            val progress = state(NavigationStatus.ON_ROUTE).copy(turnsAhead = listOf(TurnAhead(turn, 180.0), TurnAhead(ManeuverV1(2, 999.0, action, "Danach"), inM)))
            (rideHint(progress, false).spoken(progress) as RideHint.Turn).then?.action
        }
        assertEquals(ManeuverAction.TURN_RIGHT, then(ManeuverAction.TURN_RIGHT, 220.0))
        assertEquals(null, then(ManeuverAction.TURN_RIGHT, 240.0))
        assertEquals(null, then(ManeuverAction.ARRIVE, 220.0))
    }

    @Test
    fun neverShowsTurnWithoutReliablePosition() {
        assertEquals(RideHint.NoFix, rideHint(null, false))
        assertEquals(RideHint.Uncertain, rideHint(state(NavigationStatus.POSITION_UNCERTAIN), false))
        assertEquals(RideHint.Arrived, rideHint(state(NavigationStatus.ARRIVED), false))
        assertEquals(RideHint.Follow, rideHint(state(NavigationStatus.ON_ROUTE, next = null), false))
    }

    @Test
    fun lostSignalHidesOldTurnAndOldOffRouteDistance() {
        assertEquals(RideHint.SignalLost, rideHint(state(NavigationStatus.ON_ROUTE), offRoute = false, stale = true))
        assertEquals(RideHint.SignalLost, rideHint(state(NavigationStatus.OFF_ROUTE, null, 85.0), offRoute = true, stale = true))
    }

    @Test
    fun arrivalSurvivesLostSignal() {
        assertEquals(RideHint.Arrived, rideHint(state(NavigationStatus.ARRIVED), offRoute = false, stale = true))
    }

    @Test
    fun acceptedWayBackIsNotReportedAsMissingGps() {
        assertEquals(RideHint.RejoinTaken, rideHint(null, offRoute = false, rejoinTaken = true))
        assertEquals(RideHint.NoFix, rideHint(null, offRoute = false))
    }

    @Test
    fun answeringServerIsNeverReportedAsUnreachable() {
        val snap = """{"ok":false,"errorMessage":"valhalla: start snap 68.07m > 50.0m"}"""
        assertEquals(RoutingErrorCode.ENDPOINT_MISMATCH, serverErrorCode(503, snap))
        assertEquals(RoutingErrorCode.RATE_LIMITED, serverErrorCode(429, ""))
        assertEquals(RoutingErrorCode.INVALID_REQUEST, serverErrorCode(400, ""))
        listOf(200, 500, 503).forEach { assertEquals(RoutingErrorCode.ROUTE_INVALID, serverErrorCode(it, "{}")) }
    }

    @Test
    fun confirmedOffRouteWinsOverSingleUncertainFix() {
        assertEquals(RideHint.OffRoute(85.0), rideHint(state(NavigationStatus.OFF_ROUTE, null, 85.0), true))
        assertEquals(RideHint.OffRoute(null), rideHint(state(NavigationStatus.POSITION_UNCERTAIN, null, null), true))
    }

    @Test
    fun noConnectorMeansNoLine() {
        listOf(emptyList(), listOf(Coordinate(52.5, 13.4))).forEach { assertTrue("\"features\":[]" in connectorGeoJson(it)) }
        assertTrue("LineString" in connectorGeoJson(listOf(Coordinate(52.5, 13.4), Coordinate(52.6, 13.5))))
    }
}

package der.wegweiser.georouter

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.ManeuverAction
import der.wegweiser.georouter.contracts.ManeuverV1
import der.wegweiser.georouter.contracts.NavigationSessionV1
import der.wegweiser.georouter.geometry.Distance
import der.wegweiser.georouter.navigation.NavigationSessionController
import der.wegweiser.georouter.navigation.NavigationStatus
import der.wegweiser.georouter.navigation.ProgressTracker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Geführte Rückführung: Verbinder folgen, am Eintrittspunkt auf die Originalroute zurückwechseln. */
class GuidedRejoinTest {
    private var now = TEST_TIME

    // Originalroute: gerade nach Norden auf lng 13.405. Fahrer steht rund 135 m östlich davon.
    private val offPoint = Coordinate(52.52, 13.407)
    private val entry = Coordinate(52.528, 13.405)

    private suspend fun offRouteController(): NavigationSessionController {
        val request = destinationRequest()
        val controller = NavigationSessionController(
            NavigationSessionV1(
                sessionId = "s",
                originalRequest = request,
                originalRoute = validateWithReferenceSha(request),
            ),
        ) { now }
        controller.fixAt(52.52, 13.405, 0)
        repeat(3) { controller.fixAt(offPoint.lat, offPoint.lng, 10_000) }
        assertTrue(controller.tracker.isOffRoute)
        return controller
    }

    private fun NavigationSessionController.fixAt(lat: Double, lng: Double, afterMs: Long) = run {
        now += afterMs
        update(testGps(lat, lng, now))
    }

    private suspend fun connector() = validateWithReferenceSha(
        destinationRequest(requestId = "conn", start = testGps(offPoint.lat, offPoint.lng), destination = entry),
    )

    private val entryProgressM = Distance.betweenM(Coordinate(52.52, 13.405), entry)

    @Test
    fun followsConnectorAndResumesOriginalAtDistantEntryPoint() = runTest {
        val c = offRouteController()
        val connector = connector()
        assertTrue(c.startRejoin(connector, entryProgressM))
        val expected = Distance.totalM(connector.geometry) + c.tracker.totalDistanceM - entryProgressM
        assertEquals(expected, c.remainingM, 0.5)

        val before = c.remainingM
        c.fixAt(offPoint.lat, offPoint.lng, 2_000)
        val onConnector = c.fixAt(52.524, 13.406, 60_000)
        assertEquals(NavigationStatus.ON_ROUTE, onConnector.status)
        assertFalse(onConnector.shouldRequestRejoin)
        assertNotNull(c.connector)

        val resumed = c.fixAt(entry.lat, entry.lng, 60_000)
        assertEquals(NavigationStatus.ON_ROUTE, resumed.status)
        assertNull(c.connector)
        assertFalse(c.tracker.isOffRoute)
        assertTrue(c.tracker.progressM >= entryProgressM)
        assertTrue(c.remainingM < before)

        val further = c.fixAt(52.529, 13.405, 15_000)
        assertEquals(NavigationStatus.ON_ROUTE, further.status)
        assertTrue(further.progressM > entryProgressM + 50)
    }

    /** progressM zählt auf der Originalroute, die Ansage liegt aber auf dem Verbinder oder dahinter. */
    @Test
    fun maneuverDistanceIsMeasuredAlongTheWayActuallyRidden() = runTest {
        val request = destinationRequest()
        val geometry = listOf(Coordinate(52.52, 13.405), entry, Coordinate(52.529, 13.405), Coordinate(52.53, 13.405))
        val along = Distance.cumulative(geometry)
        val turnM = along[2]
        val route = validateWithReferenceSha(
            request,
            candidateFor(
                request,
                geometry,
                maneuvers = listOf(
                    ManeuverV1(2, turnM, ManeuverAction.TURN_LEFT, "Links"),
                    ManeuverV1(3, along[3], ManeuverAction.ARRIVE, "Ziel"),
                ),
            ),
        )
        val c = NavigationSessionController(NavigationSessionV1(sessionId = "s", originalRequest = request, originalRoute = route)) { now }
        val first = c.fixAt(52.5205, 13.405, 0)
        assertEquals(turnM - first.progressM, first.nextManeuverInM!!, 0.01)
        assertEquals(listOf(ManeuverAction.TURN_LEFT, ManeuverAction.ARRIVE), first.turnsAhead.map { it.maneuver.action })

        repeat(3) { c.fixAt(offPoint.lat, offPoint.lng, 10_000) }
        val connector = connector()
        assertTrue(c.startRejoin(connector, entryProgressM))
        val onConnector = c.fixAt(offPoint.lat, offPoint.lng, 2_000)
        assertEquals(ManeuverAction.TURN_LEFT, onConnector.nextManeuver?.action)
        assertEquals(Distance.totalM(connector.geometry) + turnM - entryProgressM, onConnector.nextManeuverInM!!, 2.0)
        assertEquals(listOf(ManeuverAction.TURN_LEFT, ManeuverAction.ARRIVE), onConnector.turnsAhead.map { it.maneuver.action })
        assertEquals(onConnector.nextManeuverInM!!, onConnector.turnsAhead[0].inM, 0.01)
    }

    @Test
    fun straightOnIsNoTurnAhead() = runTest {
        val request = destinationRequest()
        val geometry = listOf(Coordinate(52.52, 13.405), Coordinate(52.522, 13.405), Coordinate(52.5221, 13.405), Coordinate(52.53, 13.405))
        val along = Distance.cumulative(geometry)
        val maneuvers = listOf(ManeuverAction.STRAIGHT, ManeuverAction.SLIGHT_RIGHT, ManeuverAction.ARRIVE).mapIndexed { i, a -> ManeuverV1(i + 1, along[i + 1], a, "$a") }
        val route = validateWithReferenceSha(request, candidateFor(request, geometry, maneuvers = maneuvers))
        val c = NavigationSessionController(NavigationSessionV1(sessionId = "s", originalRequest = request, originalRoute = route)) { now }
        val state = c.fixAt(52.5205, 13.405, 0)
        assertEquals(ManeuverAction.STRAIGHT, state.nextManeuver?.action)
        assertEquals(listOf(ManeuverAction.SLIGHT_RIGHT, ManeuverAction.ARRIVE), state.turnsAhead.map { it.maneuver.action })
        assertEquals(along[2] - state.progressM, state.turnsAhead[0].inM, 0.01)
    }

    @Test
    fun resumesWhenFixSkipsConnectorArrivalRadius() = runTest {
        val c = offRouteController()
        assertTrue(c.startRejoin(connector(), entryProgressM))
        c.fixAt(offPoint.lat, offPoint.lng, 2_000)
        c.fixAt(52.524, 13.406, 60_000)
        // Rund 55 m hinter dem Eintrittspunkt: außerhalb der 20 m Ankunftszone des Verbinders.
        c.fixAt(52.5285, 13.405, 60_000)
        assertNull(c.connector)
        assertTrue(c.tracker.progressM >= entryProgressM)
    }

    @Test
    fun turnAlreadyPassedWhenJoiningIsNotAheadAnymore() = runTest {
        val request = destinationRequest()
        val geometry = listOf(Coordinate(52.52, 13.405), entry, Coordinate(52.5283, 13.405), Coordinate(52.53, 13.405))
        val along = Distance.cumulative(geometry)
        val maneuvers = listOf(ManeuverV1(2, along[2], ManeuverAction.TURN_RIGHT, "Rechts"), ManeuverV1(3, along[3], ManeuverAction.ARRIVE, "Ziel"))
        val route = validateWithReferenceSha(request, candidateFor(request, geometry, maneuvers = maneuvers))
        val c = NavigationSessionController(NavigationSessionV1(sessionId = "s", originalRequest = request, originalRoute = route)) { now }
        c.fixAt(52.52, 13.405, 0)
        repeat(3) { c.fixAt(offPoint.lat, offPoint.lng, 10_000) }
        assertTrue(c.startRejoin(connector(), entryProgressM))
        c.fixAt(52.524, 13.406, 60_000)
        // Die Abbiegung liegt rund 33 m hinter dem Eintrittspunkt, der Fahrer schon 22 m weiter.
        val joined = c.fixAt(52.5285, 13.405, 60_000)
        assertNull(c.connector)
        assertEquals(listOf(ManeuverAction.ARRIVE), joined.turnsAhead.map { it.maneuver.action })
    }

    @Test
    fun leavingConnectorFallsBackToOffRoute() = runTest {
        val c = offRouteController()
        assertTrue(c.startRejoin(connector(), entryProgressM))
        repeat(3) { c.fixAt(52.52, 13.409, 10_000) }
        assertNull(c.connector)
        assertTrue(c.tracker.isOffRoute)
    }

    @Test
    fun returningToOriginalEarlyDropsConnector() = runTest {
        val c = offRouteController()
        assertTrue(c.startRejoin(connector(), entryProgressM))
        c.fixAt(52.5201, 13.405, 20_000)
        c.fixAt(52.5202, 13.405, 6_000)
        assertNull(c.connector)
        assertFalse(c.tracker.isOffRoute)
        assertTrue(c.tracker.progressM < 100.0, "Fortschritt darf nicht zum Eintrittspunkt springen")
    }

    @Test
    fun uncertainFixKeepsConnector() = runTest {
        val c = offRouteController()
        assertTrue(c.startRejoin(connector(), entryProgressM))
        now += 2_000
        val state = c.update(testGps(offPoint.lat, offPoint.lng, now, accuracyM = 80.0))
        assertEquals(NavigationStatus.POSITION_UNCERTAIN, state.status)
        assertNotNull(c.connector)
    }

    @Test
    fun rejectsRejoinOnRouteAndInvalidEntry() = runTest {
        val request = destinationRequest()
        val c = NavigationSessionController(
            NavigationSessionV1(sessionId = "s", originalRequest = request, originalRoute = validateWithReferenceSha(request)),
        ) { now }
        assertFalse(c.startRejoin(connector(), entryProgressM))
        assertNull(c.connector)
        assertFailsWith<IllegalArgumentException> { c.startRejoin(connector(), c.tracker.totalDistanceM + 1) }
    }

    @Test
    fun detectsOffRouteWhenProjectionLiesBeyondSearchWindow() = runTest {
        val request = destinationRequest()
        val tracker = ProgressTracker(validateWithReferenceSha(request))
        // Start 200 m neben der Route, Lot rund 330 m voraus: außerhalb des Fensters.
        val states = (0L..4L).map { i -> tracker.update(testGps(52.523, 13.408, now + i * 2_000), now + i * 2_000) }
        assertEquals(NavigationStatus.OFF_ROUTE, states.last().status)
        assertEquals(0.0, tracker.progressM)
    }

    @Test
    fun positionNearLaterSectionStaysUncertain() = runTest {
        val tracker = ProgressTracker(validateWithReferenceSha(destinationRequest()))
        val states = (0L..4L).map { i -> tracker.update(testGps(52.526, 13.405, now + i * 2_000), now + i * 2_000) }
        assertTrue(states.all { it.status == NavigationStatus.POSITION_UNCERTAIN })
        assertFalse(tracker.isOffRoute)
    }
}

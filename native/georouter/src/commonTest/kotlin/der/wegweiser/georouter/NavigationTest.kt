package der.wegweiser.georouter

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.LocationSource
import der.wegweiser.georouter.contracts.ManeuverAction
import der.wegweiser.georouter.contracts.ManeuverV1
import der.wegweiser.georouter.contracts.NavigationSessionV1
import der.wegweiser.georouter.contracts.RejoinCandidate
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.RoutingError
import der.wegweiser.georouter.contracts.RoutingErrorCode
import der.wegweiser.georouter.geometry.Distance
import der.wegweiser.georouter.navigation.ManeuverAnnouncer
import der.wegweiser.georouter.navigation.NavigationSessionController
import der.wegweiser.georouter.navigation.NavigationStatus
import der.wegweiser.georouter.navigation.ProgressTracker
import der.wegweiser.georouter.navigation.RejoinEngine
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NavigationTest {

    private val longDestination = Coordinate(52.53, 13.405)

    private suspend fun longRoute() = validateWithReferenceSha(destinationRequest(destination = longDestination))

    @Test
    fun trackerInitialStateIsOnRoute() = runTest {
        val tracker = ProgressTracker(longRoute())
        assertEquals(NavigationStatus.ON_ROUTE, tracker.state.value.status)
        assertEquals(0.0, tracker.progressM)
        assertTrue(tracker.totalDistanceM > 1000.0)
    }

    @Test
    fun trackerUpdateOnRouteAdvancesProgress() = runTest {
        val tracker = ProgressTracker(longRoute())
        val t = TEST_TIME
        val state = tracker.update(testGps(52.5205, 13.405, t), t)
        assertEquals(NavigationStatus.ON_ROUTE, state.status)
        assertFalse(state.shouldRequestRejoin)
        assertTrue(state.progressM > 50.0, "progress ${state.progressM}")
        assertEquals(0, state.status.ordinal)
    }

    @Test
    fun trackerTriggersOffRouteAfterThreeFixesOverEightSeconds() = runTest {
        val tracker = ProgressTracker(longRoute())
        val t0 = TEST_TIME
        tracker.update(testGps(52.52, 13.405, t0), t0)
        val t1 = t0 + 10_000
        val off1 = tracker.update(testGps(52.52, 13.4059, t1), t1)
        assertEquals(NavigationStatus.ON_ROUTE, off1.status)
        val t2 = t1 + 4_000
        val off2 = tracker.update(testGps(52.52, 13.4059, t2), t2)
        assertEquals(NavigationStatus.ON_ROUTE, off2.status)
        val t3 = t2 + 4_000
        val off3 = tracker.update(testGps(52.52, 13.4059, t3), t3)
        assertEquals(NavigationStatus.OFF_ROUTE, off3.status)
        assertTrue(off3.shouldRequestRejoin, "first off-route transition must request rejoin")
    }

    @Test
    fun trackerSuppressesRejoinWhileActiveAndDuringCooldown() = runTest {
        val tracker = ProgressTracker(longRoute())
        val t0 = TEST_TIME
        tracker.update(testGps(52.52, 13.405, t0), t0)
        val t1 = t0 + 10_000
        val t2 = t1 + 4_000
        val t3 = t2 + 4_000
        tracker.update(testGps(52.52, 13.4059, t1), t1)
        tracker.update(testGps(52.52, 13.4059, t2), t2)
        val off = tracker.update(testGps(52.52, 13.4059, t3), t3)
        assertTrue(off.shouldRequestRejoin)

        val t4 = t3 + 1_000
        val whileActive = tracker.update(testGps(52.52, 13.4059, t4), t4)
        assertFalse(whileActive.shouldRequestRejoin)

        tracker.finishRejoin()
        val t5 = t4 + 11_000
        val inCooldown = tracker.update(testGps(52.52, 13.4059, t5), t5)
        assertFalse(inCooldown.shouldRequestRejoin, "20s cooldown since first rejoin request")

        val t6 = t5 + 8_000
        val afterCooldown = tracker.update(testGps(52.52, 13.4059, t6), t6)
        assertTrue(afterCooldown.shouldRequestRejoin)
    }

    @Test
    fun trackerReturnsOnRouteAfterTwoFixesUnderTwentyMetersForFiveSeconds() = runTest {
        val tracker = ProgressTracker(longRoute())
        val t0 = TEST_TIME
        tracker.update(testGps(52.52, 13.405, t0), t0)
        val t1 = t0 + 10_000
        val t2 = t1 + 4_000
        val t3 = t2 + 4_000
        tracker.update(testGps(52.52, 13.4059, t1), t1)
        tracker.update(testGps(52.52, 13.4059, t2), t2)
        assertEquals(NavigationStatus.OFF_ROUTE, tracker.update(testGps(52.52, 13.4059, t3), t3).status)

        val t4 = t3 + 9_000
        val stillOff = tracker.update(testGps(52.521, 13.405, t4), t4)
        assertEquals(NavigationStatus.OFF_ROUTE, stillOff.status)

        val t5 = t4 + 5_000
        val backOn = tracker.update(testGps(52.5211, 13.405, t5), t5)
        assertEquals(NavigationStatus.ON_ROUTE, backOn.status)
        assertTrue(backOn.progressM > 100.0)
    }

    @Test
    fun trackerMarksArrivalNearDestination() = runTest {
        val shortRequest = destinationRequest(destination = Coordinate(52.52027, 13.405))
        val shortRoute = validateWithReferenceSha(shortRequest)
        val tracker = ProgressTracker(shortRoute)
        val t0 = TEST_TIME
        tracker.update(testGps(52.52, 13.405, t0), t0)
        val t1 = t0 + 5_000
        val arrived = tracker.update(testGps(52.52027, 13.405, t1), t1)
        assertEquals(NavigationStatus.ARRIVED, arrived.status)
        assertTrue(arrived.progressM > 20.0)
    }

    @Test
    fun trackerMarksUncertainForBadAccuracyAgeOrderOrSource() = runTest {
        val route = longRoute()
        val t = TEST_TIME

        val badAccuracy = ProgressTracker(route)
        assertEquals(
            NavigationStatus.POSITION_UNCERTAIN,
            badAccuracy.update(testGps(52.52, 13.405, t, accuracyM = 31.0), t).status
        )

        val manual = ProgressTracker(route)
        assertEquals(
            NavigationStatus.POSITION_UNCERTAIN,
            manual.update(testManual(52.52, 13.405, t), t).status
        )

        val stale = ProgressTracker(route)
        assertEquals(
            NavigationStatus.POSITION_UNCERTAIN,
            stale.update(testGps(52.52, 13.405, t), t + 10_001).status
        )

        val outOfOrder = ProgressTracker(route)
        outOfOrder.update(testGps(52.52, 13.405, t), t)
        assertEquals(
            NavigationStatus.POSITION_UNCERTAIN,
            outOfOrder.update(testGps(52.5201, 13.405, t), t).status
        )
    }

    @Test
    fun trackerRejectsImplausibleJump() = runTest {
        val tracker = ProgressTracker(longRoute())
        val t = TEST_TIME
        tracker.update(testGps(52.52, 13.405, t), t)
        val jumped = tracker.update(testGps(52.53, 13.405, t + 1_000), t + 1_000)
        assertEquals(NavigationStatus.POSITION_UNCERTAIN, jumped.status)
        assertNull(jumped.distanceFromRouteM)
        assertFalse(jumped.shouldRequestRejoin)
    }

    @Test
    fun trackerRejectsRestoredProgressOutOfRange() = runTest {
        val route = longRoute()
        assertFailsWith<IllegalArgumentException> { ProgressTracker(route, -1.0) }
        assertFailsWith<IllegalArgumentException> { ProgressTracker(route, Distance.totalM(route.geometry) + 0.1) }
    }

    @Test
    fun trackerRejoinCandidatesRespectLookaheadAndMandatoryStopCap() = runTest {
        val tracker = ProgressTracker(longRoute())
        val t = TEST_TIME
        tracker.update(testGps(52.52, 13.405, t), t)
        val cap = tracker.rejoinCandidates(100.0)
        assertEquals(5, cap.size)
        assertTrue(cap.all { it.progressM > 0.0 && it.progressM <= 100.0 })
        assertTrue(cap.zipWithNext().all { (a, b) -> a.progressM < b.progressM })
        assertTrue(tracker.rejoinCandidates(0.0).isEmpty())
        val far = tracker.rejoinCandidates(null)
        assertEquals(5, far.size)
        assertTrue(far.all { it.progressM <= tracker.totalDistanceM })
    }

    @Test
    fun trackerExposesNextManeuverAndAnnouncerComputesDistance() = runTest {
        val request = destinationRequest(destination = longDestination)
        val geometry = defaultGeometry(request)
        val lengths = Distance.cumulative(geometry)
        val maneuver = ManeuverV1(
            geometryIndex = 1,
            distanceAlongM = lengths[1],
            action = ManeuverAction.ARRIVE,
            instruction = "Ziel erreicht"
        )
        val route = validateWithReferenceSha(request, candidateFor(request, geometry, maneuvers = listOf(maneuver)))
        val t = TEST_TIME
        val tracker = ProgressTracker(route)
        val state = tracker.update(testGps(52.5205, 13.405, t), t)
        assertNotNull(state.nextManeuver)
        assertEquals(ManeuverAction.ARRIVE, state.nextManeuver?.action)

        val announcer = ManeuverAnnouncer(route)
        val announcement = announcer.next(0.0)
        assertNotNull(announcement)
        assertEquals(lengths[1], announcement.distanceToM, 0.001)
        assertNull(announcer.next(lengths.last()))
    }

    @Test
    fun rejoinEngineFindsNextMandatoryStopProgress() = runTest {
        val stop = Coordinate(52.525, 13.405)
        val request = destinationRequest(mandatoryStops = listOf(stop))
        val route = validateWithReferenceSha(request)
        val engine = RejoinEngine(emptyList()) { TEST_TIME }
        val progress = engine.nextMandatoryStopM(route, request, 0.0, emptySet())
        assertNotNull(progress)
        assertTrue(progress in 500.0..600.0, "stop progress $progress")
        assertNull(engine.nextMandatoryStopM(route, request, 0.0, setOf(0)))
    }

    @Test
    fun rejoinEngineReturnsNullWhenMandatoryStopNotOnRoute() = runTest {
        val route = validateWithReferenceSha(destinationRequest())
        val requestWithOffRouteStop = destinationRequest(mandatoryStops = listOf(Coordinate(52.525, 13.5)))
        val engine = RejoinEngine(emptyList()) { TEST_TIME }
        assertNull(engine.nextMandatoryStopM(route, requestWithOffRouteStop, 0.0, emptySet()))
    }

    @Test
    fun rejoinEngineSkipsPassedStopAndReturnsNextMandatoryStop() = runTest {
        val first = Coordinate(52.521, 13.405)
        val second = Coordinate(52.527, 13.405)
        val request = destinationRequest(mandatoryStops = listOf(first, second))
        val route = validateWithReferenceSha(request)
        val engine = RejoinEngine(emptyList()) { TEST_TIME }
        val progress = engine.nextMandatoryStopM(route, request, 300.0, emptySet())
        assertNotNull(progress, "second mandatory stop must not be hidden by passed first stop")
        assertTrue(progress > 600.0, "expected progress of second stop, got $progress")
    }

    @Test
    fun rejoinEngineSkipsUnreachedStopBehindProgressAndKeepsOffRouteStopFromHidingNext() = runTest {
        val passed = Coordinate(52.521, 13.405)
        val later = Coordinate(52.527, 13.405)
        val request = destinationRequest(mandatoryStops = listOf(passed, later))
        val route = validateWithReferenceSha(request)
        val engine = RejoinEngine(emptyList()) { TEST_TIME }
        val progress = engine.nextMandatoryStopM(route, request, 350.0, setOf(0))
        assertNotNull(progress)
        assertTrue(progress > 600.0)
    }

    @Test
    fun rejoinEngineSelectsCandidateWithSmallestConnectorDistance() = runTest {
        val planner = FakePlanner { request -> Result.success(validateWithReferenceSha(request)) }
        val engine = RejoinEngine(listOf(planner)) { TEST_TIME }
        val near = RejoinCandidate(100.0, Coordinate(52.5209, 13.405))
        val far = RejoinCandidate(400.0, Coordinate(52.5236, 13.405))
        val selected = engine.computeConnector(
            currentPosition = testGps(52.52, 13.405),
            candidates = listOf(far, near),
            originalRequest = destinationRequest()
        )
        assertNotNull(selected)
        assertEquals(near, selected.first)
        assertTrue((selected.second.metrics.distanceM.value ?: Double.MAX_VALUE) < 200.0)
    }

    @Test
    fun rejoinEngineFallsBackFromLocalToOnlinePlanner() = runTest {
        val local = FakePlanner { Result.failure(RoutingError(RoutingErrorCode.OFFLINE_UNAVAILABLE)) }
        val online = FakePlanner { request -> Result.success(validateWithReferenceSha(request)) }
        val engine = RejoinEngine(listOf(local, online)) { TEST_TIME }
        val selected = engine.computeConnector(
            currentPosition = testGps(52.52, 13.405),
            candidates = listOf(RejoinCandidate(100.0, Coordinate(52.5209, 13.405))),
            originalRequest = destinationRequest()
        )
        assertNotNull(selected)
        assertEquals(1, local.planCalls)
        assertEquals(1, online.planCalls)
    }

    @Test
    fun rejoinEngineKeepsRequestIdWithinContractLength() = runTest {
        val longRequest = destinationRequest(requestId = "r".repeat(128))
        val capturing = FakePlanner { Result.failure(RoutingError(RoutingErrorCode.NO_ROUTE)) }
        val engine = RejoinEngine(listOf(capturing)) { TEST_TIME }
        engine.computeConnector(
            currentPosition = testGps(52.52, 13.405),
            candidates = listOf(RejoinCandidate(50.0, Coordinate(52.5205, 13.405))),
            originalRequest = longRequest
        )
        assertTrue(capturing.requests.isNotEmpty())
        val generated = capturing.requests.first().requestId
        assertTrue(generated.length in 1..128, "len=${generated.length}")
        assertTrue(generated.startsWith("rejoin_"))
    }

    @Test
    fun rejoinEngineMergesConnectorAtInterpolatedEntryPoint() = runTest {
        val originalRequest = destinationRequest(destination = longDestination)
        val original = validateWithReferenceSha(originalRequest)
        val total = Distance.totalM(original.geometry)
        val midProgress = total / 2.0
        val midPoint = Coordinate(52.525, 13.405)

        val connectorRequest = destinationRequest(
            requestId = "conn-1",
            start = testGps(52.5205, 13.405),
            destination = midPoint
        )
        val connector = validateWithReferenceSha(connectorRequest)

        val engine = RejoinEngine(emptyList()) { TEST_TIME }
        val merged = engine.mergeGeometry(connector, original, midProgress)
        assertTrue(merged.isSuccess, merged.exceptionOrNull()?.message)
        val geometry = merged.getOrThrow()
        assertEquals(connector.geometry.first(), geometry.first())
        assertEquals(original.geometry.last(), geometry.last())
        assertTrue(geometry.size >= 3)
        assertTrue(geometry.zipWithNext().none { (a, b) -> a == b }, "keine doppelten Punkte")
        val entry = geometry[1]
        assertTrue(abs(entry.lat - midPoint.lat) < 1e-6, "entry lat ${entry.lat}")
        assertTrue(abs(entry.lng - midPoint.lng) < 1e-6, "entry lng ${entry.lng}")
    }

    @Test
    fun rejoinEngineRejectsConnectorGapAndBadProgress() = runTest {
        val original = longRoute()
        val total = Distance.totalM(original.geometry)
        val connectorRequest = destinationRequest(
            requestId = "conn-gap",
            start = testGps(52.5205, 13.405),
            destination = Coordinate(52.522, 13.405)
        )
        val connector = validateWithReferenceSha(connectorRequest)
        val engine = RejoinEngine(emptyList()) { TEST_TIME }
        expectRoutingError(RoutingErrorCode.ENDPOINT_MISMATCH) {
            engine.mergeGeometry(connector, original, total / 2.0).getOrThrow()
        }
        val matchingConnector = validateWithReferenceSha(
            destinationRequest(requestId = "conn-ok", start = testGps(52.5205, 13.405), destination = Coordinate(52.525, 13.405))
        )
        expectRoutingError(RoutingErrorCode.INVALID_GEOMETRY) {
            engine.mergeGeometry(matchingConnector, original, total + 10.0).getOrThrow()
        }
        expectRoutingError(RoutingErrorCode.INVALID_GEOMETRY) {
            engine.mergeGeometry(matchingConnector, original, -1.0).getOrThrow()
        }
    }

    @Test
    fun navigationSessionControllerTracksProgressStopsAndConnector() = runTest {
        val stop = Coordinate(52.525, 13.405)
        val request = destinationRequest(mandatoryStops = listOf(stop))
        val route = validateWithReferenceSha(destinationRequest())
        val session = NavigationSessionV1(
            version = 1,
            sessionId = "session-1",
            originalRequest = request,
            originalRoute = route,
            connector = null,
            progressM = 0.0,
            reachedMandatoryStopIndices = emptyList(),
            lastPosition = null,
            packageVersion = null
        )
        val controller = NavigationSessionController(session) { TEST_TIME }
        val t = TEST_TIME
        controller.update(testGps(52.5205, 13.405, t))
        controller.markMandatoryStopReached(0)
        controller.setConnector(route)
        val snapshot = controller.snapshot()
        assertEquals("session-1", snapshot.sessionId)
        assertEquals(listOf(0), snapshot.reachedMandatoryStopIndices)
        assertEquals(route, snapshot.connector)
        assertNotNull(snapshot.lastPosition)
        assertTrue(snapshot.progressM > 50.0)
        controller.clearConnector()
        assertNull(controller.snapshot().connector)
        assertFailsWith<IllegalArgumentException> { controller.markMandatoryStopReached(1) }
    }

    @Test
    fun navigationSessionControllerRejectsMismatchedRequestAndRoute() = runTest {
        val requestA = destinationRequest(requestId = "req-a")
        val routeB = validateWithReferenceSha(destinationRequest(requestId = "req-b"))
        val session = NavigationSessionV1(
            version = 1,
            sessionId = "s",
            originalRequest = requestA,
            originalRoute = routeB,
            connector = null,
            progressM = 0.0,
            reachedMandatoryStopIndices = emptyList(),
            lastPosition = null,
            packageVersion = null
        )
        assertFailsWith<IllegalArgumentException> { NavigationSessionController(session) { TEST_TIME } }
        assertFailsWith<IllegalArgumentException> {
            NavigationSessionV1(
                version = 1,
                sessionId = "",
                originalRequest = requestA,
                originalRoute = routeB,
                connector = null,
                progressM = 0.0,
                reachedMandatoryStopIndices = emptyList(),
                lastPosition = null,
                packageVersion = null
            )
        }
    }

    @Test
    fun rejoinCandidateRejectsNegativeProgress() {
        assertFailsWith<IllegalArgumentException> { RejoinCandidate(-0.1, Coordinate(52.52, 13.405)) }
    }

    @Test
    fun navigationSessionAcceptsConnectorNullAndPackageVersion() = runTest {
        val request = destinationRequest()
        val route = validateWithReferenceSha(request)
        val session = NavigationSessionV1(
            version = 1,
            sessionId = "s-2",
            originalRequest = request,
            originalRoute = route,
            connector = route,
            progressM = 10.0,
            reachedMandatoryStopIndices = listOf(),
            lastPosition = testGps(52.5201, 13.405),
            packageVersion = "2026.12"
        )
        assertEquals("2026.12", session.packageVersion)
        assertNotNull(session.connector)
        assertEquals(LocationSource.GPS, session.lastPosition?.source)
        assertFailsWith<IllegalArgumentException> {
            session.copy(progressM = -1.0)
        }
        assertFailsWith<IllegalArgumentException> {
            session.copy(reachedMandatoryStopIndices = listOf(-1))
        }
        assertFailsWith<IllegalArgumentException> {
            session.copy(version = 2)
        }
    }

    @Test
    fun routeRequestRejectsUnconfirmedStartInInit() = runTest {
        val loc = der.wegweiser.georouter.contracts.RouteLocation(
            lat = 52.52, lng = 13.405, source = LocationSource.GPS,
            observedAt = TEST_TIME, accuracyM = 5.0, confirmed = false
        )
        assertFailsWith<IllegalArgumentException> {
            destinationRequest(start = loc)
        }
    }

    @Test
    fun mandatoryStopWithSameRequestIdIsIndependentFromRouteValidation() = runTest {
        val route = validateWithReferenceSha(destinationRequest(mandatoryStops = listOf(Coordinate(52.525, 13.405))))
        assertEquals(RouteRequestV1.Destination::class, destinationRequest()::class)
        assertTrue(route.geometry.isNotEmpty())
    }

    private fun assertFalse(value: Boolean, message: String? = null) {
        kotlin.test.assertFalse(value, message)
    }
}

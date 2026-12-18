package der.wegweiser.georouter

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.CriteriaFinding
import der.wegweiser.georouter.contracts.FindingStatus
import der.wegweiser.georouter.contracts.GuidanceCapability
import der.wegweiser.georouter.contracts.HardCriterion
import der.wegweiser.georouter.contracts.ManeuverAction
import der.wegweiser.georouter.contracts.ManeuverV1
import der.wegweiser.georouter.contracts.MetricQuality
import der.wegweiser.georouter.contracts.MetricV1
import der.wegweiser.georouter.contracts.RouteMetricsV1
import der.wegweiser.georouter.contracts.RoutingErrorCode
import der.wegweiser.georouter.geometry.BoundingBox
import der.wegweiser.georouter.geometry.Distance
import der.wegweiser.georouter.geometry.Projection
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GeometryAndValidatorTest {

    @Test
    fun distanceIsZeroForIdenticalPoints() {
        assertEquals(0.0, Distance.betweenM(Coordinate(52.52, 13.405), Coordinate(52.52, 13.405)))
    }

    @Test
    fun distanceMatchesKnownBerlinValue() {
        val alex = Coordinate(52.5219, 13.4132)
        val brandenburgerTor = Coordinate(52.5163, 13.3777)
        val d = Distance.betweenM(alex, brandenburgerTor)
        assertTrue(d in 2300.0..2700.0, "unexpected Berlin distance $d")
    }

    @Test
    fun distanceMatchesHalfEarthCircumferenceForAntipodes() {
        val d = Distance.betweenM(Coordinate(0.0, 0.0), Coordinate(0.0, 180.0))
        assertTrue(abs(d - 20015086.8) < 100.0, "antipodal distance $d")
    }

    @Test
    fun cumulativeDistancesHandleEmptyAndSinglePoint() {
        assertTrue(Distance.cumulative(emptyList()).isEmpty())
        assertEquals(listOf(0.0), Distance.cumulative(listOf(Coordinate(52.52, 13.405))))
    }

    @Test
    fun cumulativeDistancesAreMonotonicAndMatchTotal() {
        val geometry = listOf(
            Coordinate(52.52, 13.405),
            Coordinate(52.525, 13.405),
            Coordinate(52.53, 13.405)
        )
        val cumulative = Distance.cumulative(geometry)
        assertEquals(3, cumulative.size)
        assertEquals(0.0, cumulative[0])
        assertTrue(cumulative[1] > 0.0 && cumulative[2] > cumulative[1])
        assertEquals(Distance.totalM(geometry), cumulative.last())
    }

    @Test
    fun projectionMidpointYieldsHalfProgress() {
        val a = Coordinate(52.52, 13.40)
        val b = Coordinate(52.52, 13.41)
        val mid = Coordinate(52.52, 13.405)
        val result = Projection.projectSegment(mid, a, b, 100.0, 0)
        val segLen = Distance.betweenM(a, b)
        assertTrue(result.distanceM < 1.0, "midpoint distance ${result.distanceM}")
        assertTrue(abs(result.progressM - (100.0 + segLen / 2.0)) < 1.0, "progress ${result.progressM}")
        assertTrue(abs(result.point.lat - 52.52) < 1e-9)
        assertTrue(abs(result.point.lng - 13.405) < 1e-9)
    }

    @Test
    fun projectionClampsBeyondBothEnds() {
        val a = Coordinate(52.52, 13.40)
        val b = Coordinate(52.52, 13.41)
        val segLen = Distance.betweenM(a, b)
        val before = Projection.projectSegment(Coordinate(52.52, 13.39), a, b, 0.0, 0)
        assertEquals(0.0, before.progressM)
        assertEquals(a, before.point)
        val after = Projection.projectSegment(Coordinate(52.52, 13.42), a, b, 0.0, 0)
        assertTrue(abs(after.progressM - segLen) < 1e-6)
        assertEquals(b, after.point)
    }

    @Test
    fun projectionOfDegenerateSegmentReturnsStart() {
        val a = Coordinate(52.52, 13.40)
        val p = Coordinate(52.53, 13.41)
        val result = Projection.projectSegment(p, a, a, 50.0, 3)
        assertEquals(50.0, result.progressM)
        assertEquals(a, result.point)
        assertEquals(Distance.betweenM(p, a), result.distanceM)
        assertEquals(3, result.segmentIndex)
    }

    @Test
    fun projectRouteRespectsWindow() {
        val geometry = listOf(
            Coordinate(52.52, 13.40),
            Coordinate(52.52, 13.41),
            Coordinate(52.52, 13.42)
        )
        val pos = Coordinate(52.52, 13.405)
        assertNull(Projection.projectRoute(pos, geometry, minProgressM = 0.0, maxProgressM = 100.0))
        val inside = Projection.projectRoute(pos, geometry, minProgressM = 0.0, maxProgressM = 1000.0)
        assertNotNull(inside)
        assertEquals(0, inside.segmentIndex)
        val best = Projection.projectRoute(Coordinate(52.52, 13.415), geometry)
        assertNotNull(best)
        assertEquals(1, best.segmentIndex)
    }

    @Test
    fun boundingBoxContainsIntersectsAndFromPoints() {
        val box = BoundingBox(52.5, 52.6, 13.3, 13.5)
        assertTrue(Coordinate(52.55, 13.4) in box)
        assertTrue(Coordinate(52.5, 13.3) in box)
        assertTrue(Coordinate(52.7, 13.4) !in box)
        assertTrue(box.intersects(BoundingBox(52.55, 52.7, 13.4, 13.6)))
        assertTrue(!box.intersects(BoundingBox(52.7, 52.8, 13.4, 13.6)))
        val fromPoints = BoundingBox.fromPoints(
            listOf(Coordinate(52.6, 13.3), Coordinate(52.5, 13.5), Coordinate(52.55, 13.4))
        )
        assertEquals(BoundingBox(52.5, 52.6, 13.3, 13.5), fromPoints)
        assertFailsWith<IllegalArgumentException> { BoundingBox.fromPoints(emptyList()) }
        assertFailsWith<IllegalArgumentException> { BoundingBox(52.6, 52.5, 13.3, 13.5) }
    }

    @Test
    fun validatorCreatesValidatedRoute() = runTest {
        val request = destinationRequest()
        val route = validateWithReferenceSha(request)
        assertEquals(request.requestId, route.requestId)
        assertEquals(GuidanceCapability.TRACK, route.guidanceCapability)
        assertTrue(route.contentHash.length == 64)
        assertTrue(route.requestHash.length == 64)
    }

    @Test
    fun validatorReportsTurnByTurnGuidanceWhenManeuversExist() = runTest {
        val request = destinationRequest()
        val geometry = defaultGeometry(request)
        val lengths = Distance.cumulative(geometry)
        val maneuver = ManeuverV1(
            geometryIndex = 1,
            distanceAlongM = lengths[1],
            action = ManeuverAction.STRAIGHT,
            instruction = "geradeaus"
        )
        val candidate = candidateFor(request, geometry = geometry, maneuvers = listOf(maneuver))
        val route = validateWithReferenceSha(request, candidate)
        assertEquals(GuidanceCapability.TURN_BY_TURN, route.guidanceCapability)
    }

    @Test
    fun validatorRejectsStartSnapTooFar() = runTest {
        val request = destinationRequest()
        val geometry = listOf(
            Coordinate(52.5215, 13.405),
            request.destination
        )
        expectRoutingError(RoutingErrorCode.ENDPOINT_MISMATCH) {
            validateWithReferenceSha(request, candidateFor(request, geometry = geometry))
        }
    }

    @Test
    fun validatorRejectsEndSnapTooFar() = runTest {
        val request = destinationRequest()
        val geometry = listOf(
            Coordinate(request.start.lat, request.start.lng),
            Coordinate(52.54, request.destination.lng)
        )
        expectRoutingError(RoutingErrorCode.ENDPOINT_MISMATCH) {
            validateWithReferenceSha(request, candidateFor(request, geometry = geometry))
        }
    }

    @Test
    fun validatorRejectsUnknownDistanceMetric() = runTest {
        val request = destinationRequest()
        val geometry = defaultGeometry(request)
        val candidate = candidateFor(request, geometry = geometry).let { c ->
            c.copy(
                metrics = RouteMetricsV1(
                    distanceM = MetricV1(null, MetricQuality.UNKNOWN),
                    ascentM = c.metrics.ascentM,
                    durationS = c.metrics.durationS,
                    energyWh = c.metrics.energyWh
                )
            )
        }
        expectRoutingError(RoutingErrorCode.DISTANCE_MISMATCH) {
            validateWithReferenceSha(request, candidate)
        }
    }

    @Test
    fun validatorRejectsDistanceDeviationAboveFivePercent() = runTest {
        val request = destinationRequest()
        val total = Distance.totalM(defaultGeometry(request))
        expectRoutingError(RoutingErrorCode.DISTANCE_MISMATCH) {
            validateWithReferenceSha(request, candidateFor(request, distanceOverride = total * 1.06))
        }
    }

    @Test
    fun validatorAcceptsDistanceDeviationBelowFivePercent() = runTest {
        val request = destinationRequest()
        val total = Distance.totalM(defaultGeometry(request))
        val route = validateWithReferenceSha(request, candidateFor(request, distanceOverride = total * 1.049))
        assertTrue(route.contentHash.isNotEmpty())
    }

    @Test
    fun validatorChecksRoundtripTargetWithinTwentyPercent() = runTest {
        val target = 5000
        val request = roundtripRequest(targetDistanceM = target)
        // Geometrie ist ca. 6671 m lang: Abweichung > 20 % gegen 5000 m.
        expectRoutingError(RoutingErrorCode.NO_MATCHING_ROUTE) {
            validateWithReferenceSha(request)
        }
        val matching = roundtripRequest(targetDistanceM = 6671)
        val route = validateWithReferenceSha(matching)
        assertTrue(route.requestId == "req-rt")
    }

    @Test
    fun validatorRecognizesMandatoryStopOnRoute() = runTest {
        val stop = Coordinate(52.525, 13.405)
        val request = destinationRequest(mandatoryStops = listOf(stop))
        val route = validateWithReferenceSha(request)
        assertEquals(request.requestId, route.requestId)
    }

    @Test
    fun validatorRejectsMandatoryStopOffRoute() = runTest {
        val request = destinationRequest(mandatoryStops = listOf(Coordinate(52.525, 13.5)))
        expectRoutingError(RoutingErrorCode.VIA_ORDER_MISMATCH) {
            validateWithReferenceSha(request)
        }
    }

    @Test
    fun validatorRejectsMandatoryStopsOutOfOrder() = runTest {
        val request = destinationRequest(
            mandatoryStops = listOf(Coordinate(52.528, 13.405), Coordinate(52.522, 13.405))
        )
        expectRoutingError(RoutingErrorCode.VIA_ORDER_MISMATCH) {
            validateWithReferenceSha(request)
        }
    }

    @Test
    fun validatorHardCriterionRequiresWireNameAndSatisfiedStatus() = runTest {
        val request = destinationRequest(
            criteria = testCriteria(hard = listOf(HardCriterion.AVOID_FERRIES))
        )
        val satisfied = listOf(CriteriaFinding("avoid_ferries", FindingStatus.SATISFIED, "brouter:test"))
        val route = validateWithReferenceSha(request, candidateFor(request, findings = satisfied))
        assertTrue(route.contentHash.isNotEmpty())

        val wrongCase = listOf(CriteriaFinding("AVOID_FERRIES", FindingStatus.SATISFIED, "brouter:test"))
        expectRoutingError(RoutingErrorCode.UNSUPPORTED_CRITERIA) {
            validateWithReferenceSha(request, candidateFor(request, findings = wrongCase))
        }
        val unknown = listOf(CriteriaFinding("avoid_ferries", FindingStatus.UNKNOWN, "brouter:test"))
        expectRoutingError(RoutingErrorCode.UNSUPPORTED_CRITERIA) {
            validateWithReferenceSha(request, candidateFor(request, findings = unknown))
        }
        val violated = listOf(CriteriaFinding("avoid_ferries", FindingStatus.VIOLATED, "brouter:test"))
        expectRoutingError(RoutingErrorCode.UNSUPPORTED_CRITERIA) {
            validateWithReferenceSha(request, candidateFor(request, findings = violated))
        }
        expectRoutingError(RoutingErrorCode.UNSUPPORTED_CRITERIA) {
            validateWithReferenceSha(request, candidateFor(request, findings = emptyList()))
        }
    }

    @Test
    fun validatorRejectsRequestIdMismatch() = runTest {
        val request = destinationRequest(requestId = "req-a")
        val other = destinationRequest(requestId = "req-b")
        expectRoutingError(RoutingErrorCode.INVALID_GEOMETRY) {
            validateWithReferenceSha(request, candidateFor(other))
        }
    }

    @Test
    fun validatorRejectsInvalidManeuvers() = runTest {
        val request = destinationRequest()
        val geometry = defaultGeometry(request)
        val lengths = Distance.cumulative(geometry)
        val total = lengths.last()

        val outOfBounds = ManeuverV1(2, total, ManeuverAction.ARRIVE, "ankommen")
        expectRoutingError(RoutingErrorCode.INVALID_GEOMETRY) {
            validateWithReferenceSha(request, candidateFor(request, geometry, maneuvers = listOf(outOfBounds)))
        }

        val tooFarFromIndex = ManeuverV1(1, lengths[1] + 6.0, ManeuverAction.TURN_LEFT, "links")
        expectRoutingError(RoutingErrorCode.INVALID_GEOMETRY) {
            validateWithReferenceSha(request, candidateFor(request, geometry, maneuvers = listOf(tooFarFromIndex)))
        }

        val beyondTotal = ManeuverV1(1, total + 10.0, ManeuverAction.ARRIVE, "ankommen")
        expectRoutingError(RoutingErrorCode.INVALID_GEOMETRY) {
            validateWithReferenceSha(request, candidateFor(request, geometry, maneuvers = listOf(beyondTotal)))
        }

        val unordered = listOf(
            ManeuverV1(1, lengths[1], ManeuverAction.TURN_LEFT, "links"),
            ManeuverV1(0, 0.0, ManeuverAction.STRAIGHT, "start")
        )
        expectRoutingError(RoutingErrorCode.INVALID_GEOMETRY) {
            validateWithReferenceSha(request, candidateFor(request, geometry, maneuvers = unordered))
        }
    }

    @Test
    fun validatorSnapshotsMutableCandidateGeometry() = runTest {
        val request = destinationRequest()
        val mutableGeometry = defaultGeometry(request).toMutableList()
        val candidate = candidateFor(request, geometry = mutableGeometry)
        val route = validateWithReferenceSha(request, candidate)
        val originalSize = route.geometry.size
        mutableGeometry.clear()
        assertEquals(originalSize, route.geometry.size, "route must keep its snapshot")
        assertTrue(route.geometry.isNotEmpty())
    }

    @Test
    fun validatorRequestHashIsStableAcrossHardCriterionOrder() = runTest {
        val findings = listOf(
            CriteriaFinding("avoid_ferries", FindingStatus.SATISFIED, "test"),
            CriteriaFinding("avoid_unpaved", FindingStatus.SATISFIED, "test")
        )
        val unsorted = destinationRequest(
            criteria = testCriteria(hard = listOf(HardCriterion.AVOID_UNPAVED, HardCriterion.AVOID_FERRIES))
        )
        val sorted = destinationRequest(
            criteria = testCriteria(hard = listOf(HardCriterion.AVOID_FERRIES, HardCriterion.AVOID_UNPAVED))
        )
        val candidate = candidateFor(unsorted, findings = findings)
        val routeA = validateWithReferenceSha(unsorted, candidate)
        val routeB = validateWithReferenceSha(sorted, candidate)
        assertEquals(routeA.requestHash, routeB.requestHash)
        assertEquals(routeA.contentHash, routeB.contentHash)
    }
}

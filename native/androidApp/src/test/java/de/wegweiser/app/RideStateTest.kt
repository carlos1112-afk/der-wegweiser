package de.wegweiser.app

import de.wegweiser.core.device.LocationFix
import de.wegweiser.core.geo.GeoPoint
import de.wegweiser.core.geo.MetricValue
import der.wegweiser.georouter.archive.FileRouteArchive
import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.CriteriaV1
import der.wegweiser.georouter.contracts.CriteriaWeightsV1
import der.wegweiser.georouter.contracts.Engine
import der.wegweiser.georouter.contracts.ExecutionMode
import der.wegweiser.georouter.contracts.LocationSource
import der.wegweiser.georouter.contracts.ManeuverAction
import der.wegweiser.georouter.contracts.ManeuverV1
import der.wegweiser.georouter.contracts.MetricQuality
import der.wegweiser.georouter.contracts.MetricV1
import der.wegweiser.georouter.contracts.PlanningMode
import der.wegweiser.georouter.contracts.ProfileSnapshotV1
import der.wegweiser.georouter.contracts.RouteCandidateV1
import der.wegweiser.georouter.contracts.RouteLocation
import der.wegweiser.georouter.contracts.RouteMetricsV1
import der.wegweiser.georouter.contracts.RouteProvenance
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.SurfacePreference
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.geometry.Distance
import der.wegweiser.georouter.validation.RouteValidator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val a = Coordinate(52.52, 13.40)
private val b = Coordinate(52.53, 13.41)
private val c = Coordinate(52.54, 13.42)

internal fun testRequest(): RouteRequestV1 {
    val now = System.currentTimeMillis()
    return RouteRequestV1.Destination(
        version = 1,
        requestId = "test-req",
        planning = PlanningMode.STANDARD,
        start = RouteLocation(
            lat = a.lat, lng = a.lng, source = LocationSource.MANUAL,
            observedAt = now, accuracyM = null, confirmed = true,
        ),
        destination = c,
        mandatoryStops = emptyList(),
        interests = emptyList(),
        criteria = CriteriaV1(
            hard = emptyList(),
            surfacePreference = SurfacePreference.ANY,
            wishes = "",
            weights = CriteriaWeightsV1(0.5, 0.5, 0.5),
        ),
        profile = ProfileSnapshotV1(
            bike = "bicycle", batteryPercent = null, batteryCapacityWh = null,
            confirmedAt = now, consentVersion = "v1",
        ),
    )
}

internal fun testRoute(request: RouteRequestV1 = testRequest()): ValidatedRouteV1 {
    val geometry = listOf(a, b, c)
    val cum = Distance.cumulative(geometry)
    val total = cum.last()
    val candidate = RouteCandidateV1(
        version = 1,
        id = "test-route",
        requestId = request.requestId,
        execution = ExecutionMode.ONLINE,
        geometry = geometry,
        metrics = RouteMetricsV1(
            distanceM = MetricV1(total, MetricQuality.KNOWN, "test"),
            ascentM = MetricV1(null, MetricQuality.UNKNOWN),
            durationS = MetricV1(null, MetricQuality.UNKNOWN),
            energyWh = MetricV1(null, MetricQuality.UNKNOWN),
        ),
        maneuvers = listOf(
            ManeuverV1(0, 0.0, ManeuverAction.STRAIGHT, "Start"),
            ManeuverV1(1, cum[1], ManeuverAction.TURN_LEFT, "Links"),
            ManeuverV1(2, cum[2], ManeuverAction.ARRIVE, "Ziel"),
        ),
        provenance = RouteProvenance(Engine.VALHALLA, "test", "test", "bicycle"),
        criteriaFindings = emptyList(),
    )
    return runBlocking { RouteValidator.validate(request, candidate) }
}

/** WP-0.2: RideState läuft auf georouter NavigationSessionController + RideRecorder. */
class RideStateTest {

    @AfterTest
    fun tearDown() {
        RideState.stopSession()
    }

    private fun fix(point: Coordinate, ts: Long, accuracy: Double = 5.0) = LocationFix(
        point = GeoPoint(point.lat, point.lng),
        accuracyMeters = MetricValue.known(accuracy, "m", "gps"),
        timestampEpochMs = ts,
        source = "fused",
    )

    @Test
    fun startSessionCreatesSessionAndProgressAdvancesOnRoute() {
        RideState.startSession(testRoute(), testRequest())
        assertTrue(RideState.isNavigating)
        assertNotNull(RideState.session)

        val now = System.currentTimeMillis()
        RideState.onFix(fix(a, now - 4_000))
        val remainingStart = RideState.session!!.remainingM
        RideState.onFix(fix(Coordinate(52.5202, 13.4002), now - 2_000))
        val remainingAfter = RideState.session!!.remainingM

        assertNotNull(RideState.progress)
        assertTrue(RideState.progress!!.progressM >= 0.0)
        assertTrue(remainingAfter < remainingStart, "Reststrecke sollte sich ändern: $remainingStart -> $remainingAfter")
    }

    @Test
    fun remainingDistanceSaysWhatItReallyMeans() {
        RideState.startSession(testRoute(), testRequest())
        val label = { RideState.remainingLabel }
        assertEquals("Rest der Route: ${label()}", RideState.remainingSentence())
        assertEquals("Rest der Route", RideState.remainingCaption(stale = true))
        RideState.onFix(fix(a, System.currentTimeMillis()))
        assertEquals("Noch ${label()} bis zum Ziel", RideState.remainingSentence())
        assertEquals("Zuletzt noch ${label()} bis zum Ziel", RideState.remainingSentence(stale = true))
        assertEquals("zuletzt bis zum Ziel", RideState.remainingCaption(stale = true))
    }

    @Test
    fun repeatedOffRouteFixesTriggerOffRouteFlag() {
        RideState.startSession(testRoute(), testRequest())
        val far = Coordinate(52.40, 13.20)
        val now = System.currentTimeMillis()
        RideState.onFix(fix(far, now - 9_000))
        RideState.onFix(fix(far, now - 4_500))
        RideState.onFix(fix(far, now))
        assertTrue(RideState.offRoute, "drei entfernte Fixes über >= 8 s müssen off-route auslösen")
    }

    @Test
    fun stopSessionClearsSessionAndNavigationFlag() {
        RideState.startSession(testRoute(), testRequest())
        RideState.stopSession()
        assertNull(RideState.session)
        assertEquals(false, RideState.isNavigating)
    }

    @Test
    fun startingAgainWhileNavigatingReplacesSession() {
        RideState.startSession(testRoute(), testRequest())
        val first = RideState.session
        RideState.startSession(testRoute(), testRequest())
        assertTrue(RideState.isNavigating)
        assertTrue(RideState.session !== first)
    }

    private fun goOffRoute(): RejoinPlan {
        RideState.startSession(testRoute(), testRequest())
        val off = Coordinate(52.52, 13.403)
        val now = System.currentTimeMillis()
        listOf(9_000L, 4_500L, 1_000L).forEach { RideState.onFix(fix(off, now - it)) }
        assertTrue(RideState.offRoute)
        val request = (testRequest() as RouteRequestV1.Destination).copy(requestId = "conn", destination = b)
        val geometry = listOf(a, b)
        val connector = runBlocking {
            RouteValidator.validate(
                request,
                testRoute().candidate.copy(
                    id = "conn", requestId = "conn", geometry = geometry, maneuvers = emptyList(),
                    metrics = testRoute().metrics.copy(
                        distanceM = MetricV1(Distance.cumulative(geometry).last(), MetricQuality.KNOWN, "test"),
                    ),
                ),
            )
        }
        return RejoinPlan(RideState.session!!, connector, Distance.cumulative(listOf(a, b)).last(), listOf(a, b, c))
    }

    @Test
    fun acceptedRejoinBecomesActiveNavigation() {
        val plan = goOffRoute()
        assertTrue(RideState.acceptRejoin(plan))
        assertEquals(plan.geometry, RideState.rejoinGeometry)
        assertEquals(plan.connector, RideState.session!!.connector)
        assertEquals(false, RideState.offRoute)
        RideState.stopSession()
        assertNull(RideState.rejoinGeometry)
        assertEquals("—", RideState.remainingLabel)
    }

    @Test
    fun rejoinOfEndedRideIsRejected() {
        val plan = goOffRoute()
        RideState.startSession(testRoute(), testRequest())
        assertEquals(false, RideState.acceptRejoin(plan))
        assertNull(RideState.rejoinGeometry)
    }

    @Test
    fun uncertainFixKeepsOffRouteWarning() {
        goOffRoute()
        RideState.onFix(fix(Coordinate(52.52, 13.403), System.currentTimeMillis(), accuracy = 90.0))
        assertTrue(RideState.offRoute)
    }

    private fun ride() {
        RideState.startSession(testRoute(), testRequest(), "Tiergarten")
        val now = System.currentTimeMillis()
        (0..5).forEach { RideState.onFix(fix(Coordinate(a.lat + it * 0.0002, a.lng + it * 0.0002), now - 10_000 + it * 2_000L)) }
    }

    @Test
    fun endedRideIsSavedOnceWithItsGoal() {
        val log = RideState.log
        try {
            val mine = RideLog(CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined)
            mine.open(FileRouteArchive(MemoryStore()) { System.currentTimeMillis() })
            RideState.log = mine
            ride()
            RideState.stopSession()
            RideState.stopSession()
            assertEquals(listOf("Richtung Tiergarten"), mine.rides?.map { it.title })
            // Auch wer direkt neu losfährt, verliert die vorige Fahrt nicht.
            ride()
            RideState.startSession(testRoute(), testRequest())
            assertEquals(2, mine.rides?.size)
        } finally {
            RideState.stopSession()
            RideState.log = log
        }
    }
}

package der.wegweiser.georouter

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.CriteriaFinding
import der.wegweiser.georouter.contracts.CriteriaV1
import der.wegweiser.georouter.contracts.CriteriaWeightsV1
import der.wegweiser.georouter.contracts.Engine
import der.wegweiser.georouter.contracts.ExecutionMode
import der.wegweiser.georouter.contracts.HardCriterion
import der.wegweiser.georouter.contracts.LocationSource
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
import der.wegweiser.georouter.contracts.RoutingCapabilitiesV1
import der.wegweiser.georouter.contracts.RoutingError
import der.wegweiser.georouter.contracts.RoutingErrorCode
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.geometry.Distance
import der.wegweiser.georouter.validation.PureSha256
import der.wegweiser.georouter.validation.RouteValidator
import kotlin.test.fail

/** Führt einen Test in runBlocking aus und liefert garantiert Unit (JUnit4 verlangt void). */
fun runTest(block: suspend kotlinx.coroutines.CoroutineScope.() -> Any?): Unit {
    kotlinx.coroutines.runBlocking { block() }
}

const val TEST_TIME = 1_700_000_000_000L

fun testGps(
    lat: Double,
    lng: Double,
    observedAt: Long = TEST_TIME,
    accuracyM: Double = 5.0
): RouteLocation = RouteLocation(
    lat = lat,
    lng = lng,
    source = LocationSource.GPS,
    observedAt = observedAt,
    accuracyM = accuracyM,
    confirmed = true
)

fun testManual(lat: Double, lng: Double, observedAt: Long = TEST_TIME): RouteLocation =
    RouteLocation(lat, lng, LocationSource.MANUAL, observedAt, null, true)

fun testProfile(): ProfileSnapshotV1 =
    ProfileSnapshotV1("bicycle", null, null, TEST_TIME, "3")

fun testCriteria(
    hard: List<HardCriterion> = emptyList(),
    gifts: String = ""
): CriteriaV1 = CriteriaV1(
    hard = hard,
    surfacePreference = der.wegweiser.georouter.contracts.SurfacePreference.ANY,
    wishes = gifts,
    weights = CriteriaWeightsV1(0.0, 0.0, 0.0)
)

fun destinationRequest(
    requestId: String = "req-1",
    start: RouteLocation = testGps(52.52, 13.405),
    destination: Coordinate = Coordinate(52.53, 13.405),
    mandatoryStops: List<Coordinate> = emptyList(),
    interests: List<String> = emptyList(),
    criteria: CriteriaV1 = testCriteria(),
    planning: PlanningMode = PlanningMode.STANDARD
): RouteRequestV1.Destination = RouteRequestV1.Destination(
    version = 1,
    requestId = requestId,
    planning = planning,
    start = start,
    destination = destination,
    mandatoryStops = mandatoryStops,
    interests = interests,
    criteria = criteria,
    profile = testProfile()
)

fun roundtripRequest(
    requestId: String = "req-rt",
    start: RouteLocation = testGps(52.52, 13.405),
    targetDistanceM: Int = 6672
): RouteRequestV1.Roundtrip = RouteRequestV1.Roundtrip(
    version = 1,
    requestId = requestId,
    planning = PlanningMode.STANDARD,
    start = start,
    targetDistanceM = targetDistanceM,
    mandatoryStops = emptyList(),
    interests = emptyList(),
    criteria = testCriteria(),
    profile = testProfile()
)

fun defaultGeometry(request: RouteRequestV1): List<Coordinate> = when (request) {
    is RouteRequestV1.Destination -> listOf(
        Coordinate(request.start.lat, request.start.lng),
        request.destination
    )
    is RouteRequestV1.Roundtrip -> {
        val start = Coordinate(request.start.lat, request.start.lng)
        listOf(start, Coordinate(start.lat + 0.03, start.lng), start)
    }
}

fun candidateFor(
    request: RouteRequestV1,
    geometry: List<Coordinate> = defaultGeometry(request),
    distanceOverride: Double? = null,
    maneuvers: List<ManeuverV1> = emptyList(),
    findings: List<CriteriaFinding> = emptyList(),
    id: String = "cand-1"
): RouteCandidateV1 {
    val total = Distance.totalM(geometry)
    return RouteCandidateV1(
        version = 1,
        id = id,
        requestId = request.requestId,
        execution = ExecutionMode.ONLINE,
        geometry = geometry,
        metrics = RouteMetricsV1(
            distanceM = MetricV1(distanceOverride ?: total, MetricQuality.KNOWN, "test:distance"),
            ascentM = MetricV1(null, MetricQuality.UNKNOWN),
            durationS = MetricV1(null, MetricQuality.UNKNOWN),
            energyWh = MetricV1(null, MetricQuality.UNKNOWN)
        ),
        maneuvers = maneuvers,
        provenance = RouteProvenance(Engine.BROUTER, "1.7.10", "test-data", "trekking"),
        criteriaFindings = findings
    )
}

suspend fun validateWithReferenceSha(
    request: RouteRequestV1,
    candidate: RouteCandidateV1 = candidateFor(request)
): ValidatedRouteV1 = RouteValidator.validate(request, candidate, PureSha256::hashHex)

suspend fun expectRoutingError(code: RoutingErrorCode, block: suspend () -> Unit): RoutingError {
    try {
        block()
    } catch (e: RoutingError) {
        if (e.code != code) {
            fail("expected $code but was ${e.code}: ${e.message}")
        }
        return e
    }
    fail("expected RoutingError $code but nothing was thrown")
}

fun testCapabilities(
    free: Boolean = true,
    premium: Boolean = false,
    offline: Boolean = false
): RoutingCapabilitiesV1 = RoutingCapabilitiesV1(
    version = 1,
    coverage = emptyList(),
    profiles = listOf("bicycle"),
    hardCriteria = emptyList(),
    localEngine = null,
    priceVersion = "v1",
    freeEnabled = free,
    premiumEnabled = premium,
    offlineEnabled = offline
)

class FakePlanner(
    override val capabilities: RoutingCapabilitiesV1 = testCapabilities(),
    private val handler: suspend (RouteRequestV1) -> Result<ValidatedRouteV1>
) : der.wegweiser.georouter.planning.RoutePlanner {
    var planCalls = 0
    var cancelCalls = 0
    val requests = mutableListOf<RouteRequestV1>()

    override suspend fun isAvailable(): Boolean = true

    override suspend fun plan(request: RouteRequestV1): Result<ValidatedRouteV1> {
        planCalls++
        requests.add(request)
        return handler(request)
    }

    override suspend fun cancel() {
        cancelCalls++
    }
}

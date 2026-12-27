package der.wegweiser.georouter

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.HardCriterion
import der.wegweiser.georouter.contracts.MetricQuality
import der.wegweiser.georouter.contracts.PlanningMode
import der.wegweiser.georouter.contracts.PremiumJobState
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.RoutingError
import der.wegweiser.georouter.contracts.RoutingErrorCode
import der.wegweiser.georouter.contracts.RoutingJson
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.planning.FreeRoutePlanner
import der.wegweiser.georouter.planning.PremiumRoutePlanner
import der.wegweiser.georouter.planning.RouteCoordinator
import der.wegweiser.georouter.planning.RoutePlannerFactory
import der.wegweiser.georouter.platform.HttpClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PlanningTest {

    @Test
    fun coordinatorRunsFullHappyPath() = runTest {
        val request = destinationRequest()
        val route = validateWithReferenceSha(request)
        val planner = FakePlanner { Result.success(route) }
        val coordinator = RouteCoordinator(testCapabilities(), planner)
        assertEquals(RouteCoordinator.State.Idle, coordinator.state.value)
        val result = coordinator.plan(request)
        assertTrue(result.isSuccess)
        assertTrue(coordinator.state.value is RouteCoordinator.State.Preview)
        assertEquals(route, coordinator.accept())
        assertTrue(coordinator.state.value is RouteCoordinator.State.Accepted)
        coordinator.startNavigation()
        assertTrue(coordinator.state.value is RouteCoordinator.State.Navigating)
        coordinator.abortNavigation()
        assertTrue(coordinator.state.value is RouteCoordinator.State.Accepted)
        coordinator.startNavigation()
        coordinator.completeNavigation()
        assertTrue(coordinator.state.value is RouteCoordinator.State.Completed)
        assertEquals(1, planner.planCalls)
    }

    @Test
    fun coordinatorDiscardReturnsToIdle() = runTest {
        val request = destinationRequest()
        val route = validateWithReferenceSha(request)
        val coordinator = RouteCoordinator(testCapabilities(), FakePlanner { Result.success(route) })
        coordinator.plan(request)
        coordinator.discard()
        assertEquals(RouteCoordinator.State.Idle, coordinator.state.value)
    }

    @Test
    fun coordinatorRejectsInvalidTransitions() = runTest {
        val coordinator = RouteCoordinator(testCapabilities(), FakePlanner { error("unused") })
        assertFailsWith<IllegalStateException> { coordinator.accept() }
        assertFailsWith<IllegalStateException> { coordinator.discard() }
        assertFailsWith<IllegalStateException> { coordinator.startNavigation() }
        assertFailsWith<IllegalStateException> { coordinator.completeNavigation() }
        assertFailsWith<IllegalStateException> { coordinator.abortNavigation() }
    }

    @Test
    fun coordinatorRejectsPlanWhileNavigating() = runTest {
        val request = destinationRequest()
        val route = validateWithReferenceSha(request)
        val coordinator = RouteCoordinator(testCapabilities(), FakePlanner { Result.success(route) })
        coordinator.plan(request)
        coordinator.accept()
        coordinator.startNavigation()
        val error = try {
            coordinator.plan(request)
            null
        } catch (e: Exception) {
            e
        }
        assertTrue(error is IllegalStateException, "expected IllegalStateException, got $error")
        assertTrue(coordinator.state.value is RouteCoordinator.State.Navigating)
    }

    @Test
    fun coordinatorMovesToErrorOnPlannerFailure() = runTest {
        val request = destinationRequest()
        val planner = FakePlanner { Result.failure(RoutingError(RoutingErrorCode.NO_ROUTE, "keine Route")) }
        val coordinator = RouteCoordinator(testCapabilities(), planner)
        val result = coordinator.plan(request)
        assertTrue(result.isFailure)
        assertEquals(RoutingErrorCode.NO_ROUTE, (result.exceptionOrNull() as RoutingError).code)
        val state = coordinator.state.value
        assertTrue(state is RouteCoordinator.State.Error)
        assertEquals(RoutingErrorCode.NO_ROUTE, (state as RouteCoordinator.State.Error).error.code)
    }

    @Test
    fun coordinatorMapsUnexpectedPlannerExceptionToUnavailable() = runTest {
        val request = destinationRequest()
        val planner = FakePlanner { throw IllegalStateException("boom") }
        val coordinator = RouteCoordinator(testCapabilities(), planner)
        val result = coordinator.plan(request)
        assertTrue(result.isFailure)
        assertEquals(RoutingErrorCode.UNAVAILABLE, (result.exceptionOrNull() as RoutingError).code)
        assertTrue(coordinator.state.value is RouteCoordinator.State.Error)
    }

    @Test
    fun coordinatorResetCancelsInFlightAndIgnoresStaleSuccess() = runTest {
        val request = destinationRequest()
        val route = validateWithReferenceSha(request)
        val gate = CompletableDeferred<Result<ValidatedRouteV1>>()
        val planner = FakePlanner { gate.await() }
        val coordinator = RouteCoordinator(testCapabilities(), planner)
        val pending = async { coordinator.plan(request) }
        var spins = 0
        while (planner.planCalls == 0 && spins++ < 1000) yield()
        assertEquals(1, planner.planCalls)
        assertTrue(coordinator.state.value is RouteCoordinator.State.Planning)
        coordinator.reset()
        assertEquals(1, planner.cancelCalls)
        assertEquals(RouteCoordinator.State.Idle, coordinator.state.value)
        gate.complete(Result.success(route))
        val result = pending.await()
        assertTrue(result.isFailure)
        assertEquals(RoutingErrorCode.CANCELLED, (result.exceptionOrNull() as RoutingError).code)
        assertEquals(RouteCoordinator.State.Idle, coordinator.state.value)
    }

    @Test
    fun coordinatorRejectsUnregisteredDeserializedRoute() = runTest {
        val request = destinationRequest()
        val validated = validateWithReferenceSha(request)
        val json = RoutingJson.encodeToString(ValidatedRouteV1.serializer(), validated)
        val unregistered = RoutingJson.decodeFromString(ValidatedRouteV1.serializer(), json)
        val planner = FakePlanner { Result.success(unregistered) }
        val coordinator = RouteCoordinator(testCapabilities(), planner)
        val result = coordinator.plan(request)
        assertTrue(result.isFailure)
        assertEquals(RoutingErrorCode.INVALID_GEOMETRY, (result.exceptionOrNull() as RoutingError).code)
        assertTrue(coordinator.state.value is RouteCoordinator.State.Error)
    }

    @Test
    fun coordinatorSelectsTierByCapabilitiesAndPlanningMode() {
        val free = FakePlanner { error("unused") }
        val premium = FakePlanner { error("unused") }
        val offline = FakePlanner { error("unused") }

        val withPremium = RouteCoordinator(
            testCapabilities(premium = true),
            free,
            premium,
            null
        )
        assertEquals(RouteCoordinator.PlanningTier.PREMIUM, withPremium.selectTier(PlanningMode.AI))
        assertEquals(RouteCoordinator.PlanningTier.FREE, withPremium.selectTier(PlanningMode.STANDARD))

        // Offline liegt bereit, aber FREE ist aktiv: Standard bleibt online.
        val withOffline = RouteCoordinator(
            testCapabilities(premium = false, offline = true),
            free,
            null,
            offline
        )
        assertEquals(RouteCoordinator.PlanningTier.FREE, withOffline.selectTier(PlanningMode.STANDARD))
        assertEquals(RouteCoordinator.PlanningTier.NONE, withOffline.selectTier(PlanningMode.AI))

        // Offline wird nur gewählt, wenn FREE deaktiviert ist.
        val offlineOnly = RouteCoordinator(
            testCapabilities(free = false, premium = false, offline = true),
            free,
            null,
            offline
        )
        assertEquals(RouteCoordinator.PlanningTier.OFFLINE, offlineOnly.selectTier(PlanningMode.STANDARD))
        assertEquals(RouteCoordinator.PlanningTier.NONE, offlineOnly.selectTier(PlanningMode.AI))

        val withoutPremiumPlanner = RouteCoordinator(testCapabilities(premium = false), free, null, null)
        assertEquals(RouteCoordinator.PlanningTier.NONE, withoutPremiumPlanner.selectTier(PlanningMode.AI))
    }

    @Test
    fun standardWithoutAnyEnabledTierFailsClosed() = runTest {
        var freeCalls = 0
        val free = FakePlanner {
            freeCalls++
            Result.success(validateWithReferenceSha(destinationRequest()))
        }
        val coordinator = RouteCoordinator(
            testCapabilities(free = false, premium = false, offline = false),
            free, null, null,
        )
        assertEquals(RouteCoordinator.PlanningTier.NONE, coordinator.selectTier(PlanningMode.STANDARD))
        val result = coordinator.plan(destinationRequest())
        assertTrue(result.isFailure)
        assertEquals(RoutingErrorCode.UNAVAILABLE, (result.exceptionOrNull() as RoutingError).code)
        assertEquals(0, freeCalls, "free planner must not be called when FREE is disabled")
        assertTrue(coordinator.state.value is RouteCoordinator.State.Error)
    }

    @Test
    fun coordinatorRejectsAiWithoutPremiumPlannerInsteadOfSilentFreeFallback() = runTest {
        val request = destinationRequest(planning = PlanningMode.AI)
        val route = validateWithReferenceSha(request)
        val free = FakePlanner { Result.success(route) }
        val coordinator = RouteCoordinator(testCapabilities(premium = false), free, null, null)
        val result = coordinator.plan(request)
        assertTrue(result.isFailure)
        assertEquals(RoutingErrorCode.PREMIUM_UNAVAILABLE, (result.exceptionOrNull() as RoutingError).code)
        assertEquals(0, free.planCalls)
        assertTrue(coordinator.state.value is RouteCoordinator.State.Error)

        val premiumEnabledButMissing = RouteCoordinator(testCapabilities(premium = true), free, null, null)
        val second = premiumEnabledButMissing.plan(request)
        assertTrue(second.isFailure)
        assertEquals(RoutingErrorCode.PREMIUM_UNAVAILABLE, (second.exceptionOrNull() as RoutingError).code)
        assertEquals(0, free.planCalls)
    }

    @Test
    fun coordinatorUsesOfflineOnlyWhenFreeDisabled() = runTest {
        val request = destinationRequest()
        val route = validateWithReferenceSha(request)
        val free = FakePlanner { error("free must not be called") }
        val offline = FakePlanner { Result.success(route) }
        val coordinator = RouteCoordinator(
            testCapabilities(free = false, offline = true),
            free,
            null,
            offline
        )
        val result = coordinator.plan(request)
        assertTrue(result.isSuccess, result.exceptionOrNull()?.message)
        assertEquals(1, offline.planCalls)
        assertEquals(0, free.planCalls)
    }

    @Test
    fun coordinatorRoutesAiRequestToPremiumPlanner() = runTest {
        val request = destinationRequest(planning = PlanningMode.AI)
        val route = validateWithReferenceSha(request)
        val free = FakePlanner { Result.failure(RoutingError(RoutingErrorCode.PREMIUM_REQUIRED)) }
        val premium = FakePlanner { Result.success(route) }
        val coordinator = RouteCoordinator(testCapabilities(premium = true), free, premium, null)
        val result = coordinator.plan(request)
        assertTrue(result.isSuccess, result.exceptionOrNull()?.message)
        assertEquals(1, premium.planCalls)
        assertEquals(0, free.planCalls)
    }

    @Test
    fun premiumPlannerRejectsWhenDisabledWithoutBackendCalls() = runTest {
        val backend = RecordingPremiumBackend("{}")
        val planner = PremiumRoutePlanner(backend, testCapabilities(premium = false))
        val result = planner.plan(destinationRequest())
        assertTrue(result.isFailure)
        assertEquals(RoutingErrorCode.PREMIUM_UNAVAILABLE, (result.exceptionOrNull() as RoutingError).code)
        assertTrue(backend.calls.isEmpty())
    }

    @Test
    fun premiumPlannerHappyPathValidatesResultLocally() = runTest {
        val request = destinationRequest()
        val validated = validateWithReferenceSha(request)
        val serialized = RoutingJson.encodeToString(ValidatedRouteV1.serializer(), validated)
        val backend = RecordingPremiumBackend(serialized)
        val planner = PremiumRoutePlanner(backend, testCapabilities(premium = true))
        val result = planner.plan(request)
        assertTrue(result.isSuccess, result.exceptionOrNull()?.message)
        val returned = result.getOrThrow()
        assertEquals(validated.contentHash, returned.contentHash)
        assertEquals(validated.requestHash, returned.requestHash)
        assertTrue(der.wegweiser.georouter.validation.isValidatedRoute(returned))
        assertEquals("req-1:q-1", backend.lastIdempotencyKey)
        assertEquals(listOf("quote", "create", "state", "state", "result"), backend.calls)
    }

    @Test
    fun premiumPlannerRejectsResultForDifferentRequest() = runTest {
        val otherRequest = destinationRequest(requestId = "req-other")
        val otherRoute = validateWithReferenceSha(otherRequest)
        val serialized = RoutingJson.encodeToString(ValidatedRouteV1.serializer(), otherRoute)
        val backend = RecordingPremiumBackend(serialized)
        val planner = PremiumRoutePlanner(backend, testCapabilities(premium = true))
        val result = planner.plan(destinationRequest())
        assertTrue(result.isFailure)
        assertEquals(RoutingErrorCode.ROUTE_INVALID, (result.exceptionOrNull() as RoutingError).code)
    }

    @Test
    fun premiumPlannerRejectsTamperedContentHash() = runTest {
        val request = destinationRequest()
        val validated = validateWithReferenceSha(request)
        val serialized = RoutingJson.encodeToString(ValidatedRouteV1.serializer(), validated)
            .replace(validated.contentHash, "0".repeat(64))
        val backend = RecordingPremiumBackend(serialized)
        val planner = PremiumRoutePlanner(backend, testCapabilities(premium = true))
        val result = planner.plan(request)
        assertTrue(result.isFailure)
        assertEquals(RoutingErrorCode.ROUTE_INVALID, (result.exceptionOrNull() as RoutingError).code)
    }

    @Test
    fun premiumPlannerReportsFailedJobState() = runTest {
        val backend = object : PremiumRoutePlanner.PremiumBackend {
            override suspend fun quote(request: RouteRequestV1) = PremiumRoutePlanner.Quote("q", 1, TEST_TIME + 1000)
            override suspend fun create(quote: PremiumRoutePlanner.Quote, idempotencyKey: String) = PremiumRoutePlanner.JobHandle("j")
            override suspend fun jobState(handle: PremiumRoutePlanner.JobHandle) =
                PremiumRoutePlanner.JobStatus(PremiumJobState.FAILED, RoutingErrorCode.BUDGET_EXCEEDED)
            override suspend fun result(handle: PremiumRoutePlanner.JobHandle) = PremiumRoutePlanner.SerializedResult("{}")
            override suspend fun cancel(handle: PremiumRoutePlanner.JobHandle) = true
        }
        val planner = PremiumRoutePlanner(backend, testCapabilities(premium = true))
        val result = planner.plan(destinationRequest())
        assertTrue(result.isFailure)
        assertEquals(RoutingErrorCode.BUDGET_EXCEEDED, (result.exceptionOrNull() as RoutingError).code)
    }

    @Test
    fun premiumPlannerMapsUnexpectedBackendExceptionToUnavailable() = runTest {
        val backend = object : PremiumRoutePlanner.PremiumBackend {
            override suspend fun quote(request: RouteRequestV1): PremiumRoutePlanner.Quote = throw IllegalStateException("down")
            override suspend fun create(quote: PremiumRoutePlanner.Quote, idempotencyKey: String) = PremiumRoutePlanner.JobHandle("j")
            override suspend fun jobState(handle: PremiumRoutePlanner.JobHandle) = PremiumRoutePlanner.JobStatus(PremiumJobState.READY)
            override suspend fun result(handle: PremiumRoutePlanner.JobHandle) = PremiumRoutePlanner.SerializedResult("{}")
            override suspend fun cancel(handle: PremiumRoutePlanner.JobHandle) = true
        }
        val planner = PremiumRoutePlanner(backend, testCapabilities(premium = true))
        val result = planner.plan(destinationRequest())
        assertTrue(result.isFailure)
        assertEquals(RoutingErrorCode.UNAVAILABLE, (result.exceptionOrNull() as RoutingError).code)
    }

    @Test
    fun premiumPlannerCancelAbortsInFlightPolling() = runTest {
        val firstState = CompletableDeferred<Unit>()
        val backend = object : PremiumRoutePlanner.PremiumBackend {
            override suspend fun quote(request: RouteRequestV1) = PremiumRoutePlanner.Quote("q", 1, TEST_TIME + 1000)
            override suspend fun create(quote: PremiumRoutePlanner.Quote, idempotencyKey: String) = PremiumRoutePlanner.JobHandle("j")
            override suspend fun jobState(handle: PremiumRoutePlanner.JobHandle): PremiumRoutePlanner.JobStatus {
                firstState.complete(Unit)
                return PremiumRoutePlanner.JobStatus(PremiumJobState.RUNNING)
            }
            override suspend fun result(handle: PremiumRoutePlanner.JobHandle) = PremiumRoutePlanner.SerializedResult("{}")
            override suspend fun cancel(handle: PremiumRoutePlanner.JobHandle): Boolean {
                cancelCalls++
                return true
            }
            var cancelCalls = 0
        }
        val planner = PremiumRoutePlanner(backend, testCapabilities(premium = true))
        val pending = async { planner.plan(destinationRequest()) }
        firstState.await()
        planner.cancel()
        val result = pending.await()
        assertTrue(result.isFailure)
        assertEquals(RoutingErrorCode.CANCELLED, (result.exceptionOrNull() as RoutingError).code)
        assertTrue(backend.cancelCalls >= 1)
    }

    @Test
    fun freePlannerBuildsValidEscapedCallableBody() {
        val planner = FreeRoutePlanner(
            HttpClient(1_000),
            "https://example.invalid/computeFreeRoute",
            testCapabilities(free = true),
            "1.7.10",
            "data-1"
        )
        val request = destinationRequest(requestId = "req\"quoted")
        val body = planner.buildCallableBody(request)
        val outer = RoutingJson.parseToJsonElement(body) as JsonObject
        val data = outer["data"] as JsonObject
        assertEquals("destination", (data["kind"] as JsonPrimitive).content)
        val reparsed = RoutingJson.decodeFromJsonElement(RouteRequestV1.serializer(), data)
        assertEquals("req\"quoted", reparsed.requestId)
        val explicit = RoutingJson.parseToJsonElement(body)
        assertTrue(explicit is JsonObject)
    }

    @Test
    fun freePlannerRejectsRoundtripAndHardCriteriaBeforeNetwork() = runTest {
        val planner = FreeRoutePlanner(
            HttpClient(1_000),
            "https://example.invalid/computeFreeRoute",
            testCapabilities(free = true),
            "1.7.10",
            "data-1"
        )
        expectRoutingError(RoutingErrorCode.NO_MATCHING_ROUTE) {
            planner.plan(roundtripRequest()).getOrThrow()
        }
        expectRoutingError(RoutingErrorCode.PREMIUM_REQUIRED) {
            planner.plan(destinationRequest(criteria = testCriteria(hard = listOf(HardCriterion.AVOID_FERRIES)))).getOrThrow()
        }
    }

    @Test
    fun freePlannerRejectsPersonalizedBoundaryBeforeNetwork() = runTest {
        val planner = freePlanner()
        val base = destinationRequest() as RouteRequestV1.Destination
        val personalized = listOf(
            base.copy(interests = listOf("Aussicht")),
            base.copy(criteria = base.criteria.copy(surfacePreference = der.wegweiser.georouter.contracts.SurfacePreference.GRAVEL)),
            base.copy(criteria = base.criteria.copy(wishes = "ruhig")),
            base.copy(criteria = base.criteria.copy(weights = der.wegweiser.georouter.contracts.CriteriaWeightsV1(0.5, 0.0, 0.0))),
            base.copy(criteria = base.criteria.copy(weights = der.wegweiser.georouter.contracts.CriteriaWeightsV1(0.0, 0.5, 0.0))),
            base.copy(criteria = base.criteria.copy(weights = der.wegweiser.georouter.contracts.CriteriaWeightsV1(0.0, 0.0, 0.5))),
            base.copy(profile = base.profile.copy(batteryPercent = 50.0)),
            base.copy(profile = base.profile.copy(batteryCapacityWh = 500.0))
        )
        for (request in personalized) {
            expectRoutingError(RoutingErrorCode.PREMIUM_REQUIRED) {
                planner.plan(request).getOrThrow()
            }
        }
        expectRoutingError(RoutingErrorCode.PREMIUM_UNAVAILABLE) {
            planner.plan(base.copy(planning = PlanningMode.AI)).getOrThrow()
        }
        expectRoutingError(RoutingErrorCode.CONSENT_REQUIRED) {
            planner.plan(base.copy(profile = base.profile.copy(consentVersion = "2"))).getOrThrow()
        }
        // flat=1 bleibt im kostenlosen Rahmen (Netzfehler ist erlaubt, Boundary-Fehler nicht).
        val flatAllowed = try {
            planner.plan(
                base.copy(criteria = base.criteria.copy(weights = der.wegweiser.georouter.contracts.CriteriaWeightsV1(0.0, 0.0, 1.0)))
            ).getOrThrow()
            true
        } catch (e: RoutingError) {
            e.code != RoutingErrorCode.PREMIUM_REQUIRED && e.code != RoutingErrorCode.CONSENT_REQUIRED
        }
        assertTrue(flatAllowed, "flat=1 must pass the free boundary")
    }

    @Test
    fun freePlannerRejectsWhenDisabled() = runTest {
        val planner = FreeRoutePlanner(
            HttpClient(1_000),
            "https://example.invalid/computeFreeRoute",
            testCapabilities(free = false),
            "1.7.10",
            "data-1"
        )
        expectRoutingError(RoutingErrorCode.UNAVAILABLE) {
            planner.plan(destinationRequest()).getOrThrow()
        }
    }

    private fun freePlanner(): FreeRoutePlanner = FreeRoutePlanner(
        HttpClient(1_000),
        "https://example.invalid/computeFreeRoute",
        testCapabilities(free = true),
        "1.7.10",
        "data-1"
    )

    @Test
    fun freePlannerParsesCallableResultEnvelope() = runTest {
        val request = destinationRequest()
        val route = validateWithReferenceSha(request)
        val routeJson = RoutingJson.encodeToString(ValidatedRouteV1.serializer(), route)
        val planner = freePlanner()
        val parsed = planner.parseResponse(request, """{"result":{"route":$routeJson}}""")
        assertEquals(route.candidate.geometry, parsed.candidate.geometry)
        assertEquals(route.contentHash, parsed.contentHash)
        assertEquals(route.requestHash, parsed.requestHash)
    }

    @Test
    fun freePlannerParsesDirectValidatedRouteJson() = runTest {
        val request = destinationRequest()
        val route = validateWithReferenceSha(request)
        val routeJson = RoutingJson.encodeToString(ValidatedRouteV1.serializer(), route)
        val parsed = freePlanner().parseResponse(request, routeJson)
        assertEquals(route.contentHash, parsed.contentHash)
        assertEquals(request.requestId, parsed.candidate.requestId)
    }

    @Test
    fun freePlannerRejectsCallableResultForDifferentRequest() = runTest {
        val request = destinationRequest()
        val other = validateWithReferenceSha(destinationRequest(requestId = "req-2"))
        val json = RoutingJson.encodeToString(ValidatedRouteV1.serializer(), other)
        expectRoutingError(RoutingErrorCode.INVALID_GEOMETRY) {
            freePlanner().parseResponse(request, """{"result":{"route":$json}}""")
        }
    }

    @Test
    fun freePlannerParsesGeoJsonFeatureCollection() {
        val request = destinationRequest()
        val body = """
            {"type":"FeatureCollection","features":[
              {"type":"Feature","geometry":{"type":"LineString","coordinates":[[13.405,52.52],[13.415,52.53]]},
               "properties":{"track-length":1234.5}}
            ]}
        """.trimIndent()
        val parsed = freePlanner().parseResponse(request, body)
        assertEquals(2, parsed.candidate.geometry.size)
        assertEquals(Coordinate(52.52, 13.405), parsed.candidate.geometry.first())
        assertEquals(Coordinate(52.53, 13.415), parsed.candidate.geometry.last())
        assertEquals(1234.5, parsed.candidate.metrics.distanceM.value)
        assertEquals(MetricQuality.KNOWN, parsed.candidate.metrics.distanceM.quality)
        assertEquals(request.requestId, parsed.candidate.requestId)
    }

    @Test
    fun freePlannerRejectsGeoJsonWithoutValidTrackLength() = runTest {
        val request = destinationRequest()
        val missing = """
            {"type":"Feature","geometry":{"type":"LineString","coordinates":[[13.405,52.52],[13.405,52.53]]},
             "properties":{}}
        """.trimIndent()
        expectRoutingError(RoutingErrorCode.INVALID_GEOMETRY) {
            freePlanner().parseResponse(request, missing)
        }
        val zero = """
            {"type":"FeatureCollection","features":[{"type":"Feature",
             "geometry":{"type":"LineString","coordinates":[[13.405,52.52],[13.405,52.53]]},
             "properties":{"track-length":0}}]}
        """.trimIndent()
        expectRoutingError(RoutingErrorCode.INVALID_GEOMETRY) {
            freePlanner().parseResponse(request, zero)
        }
    }

    @Test
    fun freePlannerRejectsMalformedResponses() = runTest {
        val planner = freePlanner()
        val request = destinationRequest()
        expectRoutingError(RoutingErrorCode.INVALID_GEOMETRY) { planner.parseResponse(request, "{oops") }
        expectRoutingError(RoutingErrorCode.INVALID_GEOMETRY) { planner.parseResponse(request, "[]") }
        val twoFeatures = """
            {"type":"FeatureCollection","features":[
              {"type":"Feature","geometry":{"type":"LineString","coordinates":[[13.405,52.52],[13.406,52.52]]}},
              {"type":"Feature","geometry":{"type":"LineString","coordinates":[[13.406,52.52],[13.407,52.52]]}}
            ]}
        """.trimIndent()
        expectRoutingError(RoutingErrorCode.INVALID_GEOMETRY) { planner.parseResponse(request, twoFeatures) }
        val wrongGeometry = """
            {"type":"Feature","geometry":{"type":"Point","coordinates":[13.405,52.52]}}
        """.trimIndent()
        expectRoutingError(RoutingErrorCode.INVALID_GEOMETRY) { planner.parseResponse(request, wrongGeometry) }
        val outOfRange = """
            {"type":"Feature","geometry":{"type":"LineString","coordinates":[[13.405,95.0],[13.406,52.52]]}}
        """.trimIndent()
        expectRoutingError(RoutingErrorCode.INVALID_GEOMETRY) { planner.parseResponse(request, outOfRange) }
        expectRoutingError(RoutingErrorCode.NO_ROUTE) { planner.parseResponse(request, """{"type":"Nonsense","properties":{}}""") }
    }

    @Test
    fun routePlannerFactoryBuildsHonestDisabledPlanners() {
        val planners = RoutePlannerFactory.create(
            HttpClient(1_000),
            "https://example.invalid/computeFreeRoute",
            testCapabilities(free = true, premium = false, offline = false)
        )
        assertTrue(planners.free is FreeRoutePlanner)
        assertEquals(null, planners.premium)
        assertEquals(null, planners.offline)
        val coordinator = RoutePlannerFactory.coordinator(planners)
        assertEquals(RouteCoordinator.State.Idle, coordinator.state.value)
    }

    private class RecordingPremiumBackend(private val resultJson: String) : PremiumRoutePlanner.PremiumBackend {
        val calls = mutableListOf<String>()
        var lastIdempotencyKey: String? = null
        private val states = ArrayDeque(listOf(PremiumJobState.RUNNING, PremiumJobState.READY))

        override suspend fun quote(request: RouteRequestV1): PremiumRoutePlanner.Quote {
            calls.add("quote")
            return PremiumRoutePlanner.Quote("q-1", 1, TEST_TIME + 300_000)
        }

        override suspend fun create(
            quote: PremiumRoutePlanner.Quote,
            idempotencyKey: String
        ): PremiumRoutePlanner.JobHandle {
            calls.add("create")
            lastIdempotencyKey = idempotencyKey
            return PremiumRoutePlanner.JobHandle("job-1")
        }

        override suspend fun jobState(handle: PremiumRoutePlanner.JobHandle): PremiumRoutePlanner.JobStatus {
            calls.add("state")
            val next = states.removeFirstOrNull() ?: PremiumJobState.READY
            return PremiumRoutePlanner.JobStatus(next)
        }

        override suspend fun result(handle: PremiumRoutePlanner.JobHandle): PremiumRoutePlanner.SerializedResult {
            calls.add("result")
            return PremiumRoutePlanner.SerializedResult(resultJson)
        }

        override suspend fun cancel(handle: PremiumRoutePlanner.JobHandle): Boolean {
            calls.add("cancel")
            return true
        }
    }
}

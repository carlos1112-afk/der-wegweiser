package der.wegweiser.georouter

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.CriteriaFinding
import der.wegweiser.georouter.contracts.CriteriaV1
import der.wegweiser.georouter.contracts.CriteriaWeightsV1
import der.wegweiser.georouter.contracts.Engine
import der.wegweiser.georouter.contracts.ExecutionMode
import der.wegweiser.georouter.contracts.FindingStatus
import der.wegweiser.georouter.contracts.GuidanceCapability
import der.wegweiser.georouter.contracts.HardCriterion
import der.wegweiser.georouter.contracts.LocationSource
import der.wegweiser.georouter.contracts.ManeuverAction
import der.wegweiser.georouter.contracts.ManeuverV1
import der.wegweiser.georouter.contracts.MetricQuality
import der.wegweiser.georouter.contracts.MetricV1
import der.wegweiser.georouter.contracts.PlanningMode
import der.wegweiser.georouter.contracts.PremiumJobState
import der.wegweiser.georouter.contracts.ProfileSnapshotV1
import der.wegweiser.georouter.contracts.RouteCandidateV1
import der.wegweiser.georouter.contracts.RouteLocation
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.RoutingError
import der.wegweiser.georouter.contracts.RoutingErrorCode
import der.wegweiser.georouter.contracts.RoutingJson
import der.wegweiser.georouter.contracts.SurfacePreference
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.validation.PureSha256
import der.wegweiser.georouter.validation.canonicalJson
import der.wegweiser.georouter.validation.canonicalOf
import der.wegweiser.georouter.validation.isValidatedRoute
import der.wegweiser.georouter.validation.jsNumberToString
import der.wegweiser.georouter.validation.parseRouteRequest
import der.wegweiser.georouter.validation.sha256
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ContractsAndHashTest {

    @Test
    fun coordinateRejectsInvalidValues() {
        assertFailsWith<IllegalArgumentException> { Coordinate(90.0001, 0.0) }
        assertFailsWith<IllegalArgumentException> { Coordinate(-90.0001, 0.0) }
        assertFailsWith<IllegalArgumentException> { Coordinate(0.0, 180.0001) }
        assertFailsWith<IllegalArgumentException> { Coordinate(0.0, -180.0001) }
        assertFailsWith<IllegalArgumentException> { Coordinate(Double.NaN, 0.0) }
        assertFailsWith<IllegalArgumentException> { Coordinate(0.0, Double.POSITIVE_INFINITY) }
    }

    @Test
    fun routeLocationValidatesSourceRules() {
        assertFailsWith<IllegalArgumentException> {
            RouteLocation(52.0, 13.0, LocationSource.GPS, TEST_TIME, null, true)
        }
        assertFailsWith<IllegalArgumentException> {
            RouteLocation(52.0, 13.0, LocationSource.GPS, TEST_TIME, 1000.1, true)
        }
        assertFailsWith<IllegalArgumentException> {
            RouteLocation(52.0, 13.0, LocationSource.MANUAL, TEST_TIME, 5.0, true)
        }
        // Wie TS parseRouteRequest ist der Zeitstempel 0 zulässig.
        assertEquals(0L, RouteLocation(52.0, 13.0, LocationSource.GPS, 0L, 5.0, true).observedAt)
        assertFailsWith<IllegalArgumentException> {
            RouteLocation(52.0, 13.0, LocationSource.GPS, -1L, 5.0, true)
        }
        assertFailsWith<IllegalArgumentException> {
            RouteLocation(52.0, 13.0, LocationSource.GPS, Long.MAX_VALUE, 5.0, true)
        }
        assertEquals(LocationSource.MANUAL, testManual(52.0, 13.0).source)
    }

    @Test
    fun profileSnapshotValidatesBounds() {
        assertFailsWith<IllegalArgumentException> { ProfileSnapshotV1("car", null, null, TEST_TIME, "3") }
        assertFailsWith<IllegalArgumentException> { ProfileSnapshotV1("bicycle", 100.1, null, TEST_TIME, "3") }
        assertFailsWith<IllegalArgumentException> { ProfileSnapshotV1("bicycle", null, 0.5, TEST_TIME, "3") }
        assertFailsWith<IllegalArgumentException> { ProfileSnapshotV1("bicycle", null, null, TEST_TIME, "") }
        assertEquals(0L, ProfileSnapshotV1("bicycle", null, null, 0L, "3").confirmedAt)
        assertFailsWith<IllegalArgumentException> { ProfileSnapshotV1("bicycle", null, null, -1L, "3") }
    }

    @Test
    fun criteriaRejectsDuplicatesAndWeightsOutOfRange() {
        assertFailsWith<IllegalArgumentException> {
            testCriteria(hard = listOf(HardCriterion.AVOID_FERRIES, HardCriterion.AVOID_FERRIES))
        }
        assertFailsWith<IllegalArgumentException> { CriteriaWeightsV1(1.1, 0.0, 0.0) }
        assertEquals(1.0, CriteriaWeightsV1(0.0, 1.0, 0.5).nature)
    }

    @Test
    fun roundtripRequestValidatesTargetDistance() {
        assertFailsWith<IllegalArgumentException> { roundtripRequest(targetDistanceM = 4999) }
        assertFailsWith<IllegalArgumentException> { roundtripRequest(targetDistanceM = 120_001) }
        assertEquals(5000, roundtripRequest(targetDistanceM = 5000).targetDistanceM)
    }

    @Test
    fun requestSerializationUsesTsWireNames() {
        val json = RoutingJson.encodeToString(RouteRequestV1.serializer(), destinationRequest())
        assertTrue(json.contains("\"kind\":\"destination\""), json)
        assertTrue(json.contains("\"planning\":\"standard\""), json)
        assertTrue(json.contains("\"source\":\"gps\""), json)
        assertTrue(json.contains("\"surfacePreference\":\"any\""), json)
        assertTrue(json.contains("\"bike\":\"bicycle\""), json)
        val decoded = RoutingJson.decodeFromString(RouteRequestV1.serializer(), json)
        assertEquals(destinationRequest(), decoded)
    }

    @Test
    fun roundtripRequestSerializesKindRoundtrip() {
        val json = RoutingJson.encodeToString(RouteRequestV1.serializer(), roundtripRequest())
        assertTrue(json.contains("\"kind\":\"roundtrip\""), json)
        assertTrue(json.contains("\"targetDistanceM\":6672"), json)
        assertFalse(json.contains("\"destination\""), json)
    }

    @Test
    fun enumWireNamesMatchTsContract() {
        assertEquals("\"gps\"", RoutingJson.encodeToString(LocationSource.GPS))
        assertEquals("\"manual\"", RoutingJson.encodeToString(LocationSource.MANUAL))
        assertEquals("\"saved\"", RoutingJson.encodeToString(LocationSource.SAVED))
        assertEquals("\"standard\"", RoutingJson.encodeToString(PlanningMode.STANDARD))
        assertEquals("\"ai\"", RoutingJson.encodeToString(PlanningMode.AI))
        assertEquals("\"avoid_ferries\"", RoutingJson.encodeToString(HardCriterion.AVOID_FERRIES))
        assertEquals("\"avoid_unpaved\"", RoutingJson.encodeToString(HardCriterion.AVOID_UNPAVED))
        assertEquals("\"asphalt\"", RoutingJson.encodeToString(SurfacePreference.ASPHALT))
        assertEquals("\"any\"", RoutingJson.encodeToString(SurfacePreference.ANY))
        assertEquals("\"known\"", RoutingJson.encodeToString(MetricQuality.KNOWN))
        assertEquals("\"estimated\"", RoutingJson.encodeToString(MetricQuality.ESTIMATED))
        assertEquals("\"unknown\"", RoutingJson.encodeToString(MetricQuality.UNKNOWN))
        assertEquals("\"turn-left\"", RoutingJson.encodeToString(ManeuverAction.TURN_LEFT))
        assertEquals("\"arrive\"", RoutingJson.encodeToString(ManeuverAction.ARRIVE))
        assertEquals("\"online\"", RoutingJson.encodeToString(ExecutionMode.ONLINE))
        assertEquals("\"local\"", RoutingJson.encodeToString(ExecutionMode.LOCAL))
        assertEquals("\"brouter\"", RoutingJson.encodeToString(Engine.BROUTER))
        assertEquals("\"openrouteservice\"", RoutingJson.encodeToString(Engine.OPENROUTESERVICE))
        assertEquals("\"satisfied\"", RoutingJson.encodeToString(FindingStatus.SATISFIED))
        assertEquals("\"turn_by_turn\"", RoutingJson.encodeToString(GuidanceCapability.TURN_BY_TURN))
        assertEquals("\"cancelled\"", RoutingJson.encodeToString(PremiumJobState.CANCELLED))
    }

    @Test
    fun metricQualityRulesAreEnforced() {
        assertFailsWith<IllegalArgumentException> { MetricV1(null, MetricQuality.KNOWN, "x") }
        assertFailsWith<IllegalArgumentException> { MetricV1(1.0, MetricQuality.UNKNOWN) }
        assertFailsWith<IllegalArgumentException> { MetricV1(1.0, MetricQuality.KNOWN, null) }
        assertFailsWith<IllegalArgumentException> { MetricV1(-1.0, MetricQuality.KNOWN, "x") }
        assertFailsWith<IllegalArgumentException> { MetricV1(Double.NaN, MetricQuality.ESTIMATED, "x") }
        assertEquals(null, MetricV1(null, MetricQuality.UNKNOWN).value)
    }

    @Test
    fun maneuverValidatesBounds() {
        assertFailsWith<IllegalArgumentException> {
            ManeuverV1(-1, 0.0, ManeuverAction.STRAIGHT, "go")
        }
        assertFailsWith<IllegalArgumentException> {
            ManeuverV1(0, -0.1, ManeuverAction.STRAIGHT, "go")
        }
        assertFailsWith<IllegalArgumentException> {
            ManeuverV1(0, 0.0, ManeuverAction.STRAIGHT, "")
        }
        assertFailsWith<IllegalArgumentException> {
            ManeuverV1(0, 0.0, ManeuverAction.STRAIGHT, "go", "")
        }
    }

    @Test
    fun candidateRejectsAntimeridianAndTooFewPoints() {
        val request = destinationRequest()
        val geometry = listOf(Coordinate(0.0, 179.0), Coordinate(0.0, -179.0))
        assertFailsWith<IllegalArgumentException> { candidateFor(request, geometry = geometry) }
        assertFailsWith<IllegalArgumentException> {
            candidateFor(request, geometry = listOf(Coordinate(52.52, 13.405)))
        }
    }

    @Test
    fun canonicalJsonSortsKeysAndMatchesJsNumberFormatting() {
        val element = RoutingJson.parseToJsonElement(
            """{"b":1.0,"a":0.0,"z":-0.0,"nested":{"z":-0.0,"y":[1e3,1.0]},"txt":"x"}"""
        )
        assertEquals(
            """{"a":0,"b":1,"nested":{"y":[1000,1],"z":0},"txt":"x","z":0}""",
            canonicalJson(element)
        )
    }

    @Test
    fun jsNumberFormattingMatchesJsonStringifyThresholds() {
        assertEquals("0", jsNumberToString(0.0))
        assertEquals("0", jsNumberToString(-0.0))
        assertEquals("1", jsNumberToString(1.0))
        assertEquals("0.1", jsNumberToString(0.1))
        assertEquals("0.000001", jsNumberToString(1.0e-6))
        assertEquals("0.0000123", jsNumberToString(1.23e-5))
        assertEquals("1e-7", jsNumberToString(1.0e-7))
        assertEquals("100000000000000000000", jsNumberToString(1.0e20))
        assertEquals("1e+21", jsNumberToString(1.0e21))
        assertEquals("-2.5", jsNumberToString(-2.5))
        assertFailsWith<RoutingError> { jsNumberToString(Double.NaN) }
        assertFailsWith<RoutingError> { jsNumberToString(Double.NEGATIVE_INFINITY) }
    }

    @Test
    fun canonicalJsonEscapesStringsLikeJsonStringify() {
        val value = "a\"b\\c\n\t\r\u0001\u000C"
        assertEquals("\"a\\\"b\\\\c\\n\\t\\r\\u0001\\f\"", canonicalJson(JsonPrimitive(value)))
    }

    @Test
    fun canonicalJsonRejectsNonFiniteNumbers() {
        assertFailsWith<RoutingError> { canonicalJson(JsonPrimitive(Double.NaN)) }
        assertFailsWith<RoutingError> { canonicalJson(JsonArray(listOf(JsonPrimitive(Double.POSITIVE_INFINITY)))) }
    }

    @Test
    fun pureSha256MatchesFipsVectors() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            PureSha256.hashHex("")
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            PureSha256.hashHex("abc")
        )
        assertEquals(
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
            PureSha256.hashHex("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq")
        )
    }

    @Test
    fun platformSha256MatchesReference() = runTest {
        val inputs = listOf("", "abc", "Grüße 🌍", "x".repeat(1000))
        for (input in inputs) {
            assertEquals(PureSha256.hashHex(input), sha256(input), "sha256 mismatch for len=${input.length}")
        }
    }

    @Test
    fun parseRouteRequestRejectsMissingOrInvalidFields() = runTest {
        val base = RoutingJson.parseToJsonElement(
            RoutingJson.encodeToString(RouteRequestV1.serializer(), destinationRequest())
        ) as JsonObject

        val cases: List<JsonElement> = listOf(
            JsonObject(base - "version"),
            JsonObject(base - "mandatoryStops"),
            JsonObject(base - "interests"),
            JsonObject(base - "kind"),
            JsonObject(base - "start"),
            JsonObject(base + ("kind" to JsonPrimitive("bogus"))),
            JsonObject(base + ("targetDistanceM" to JsonPrimitive(5000)))
        )
        for (case in cases) {
            expectRoutingError(RoutingErrorCode.INVALID_REQUEST) { parseRouteRequest(case) }
        }
        expectRoutingError(RoutingErrorCode.INVALID_REQUEST) { parseRouteRequest("{not json") }
        expectRoutingError(RoutingErrorCode.INVALID_REQUEST) { parseRouteRequest("[]") }

        val start = base["start"] as JsonObject
        val missingAccuracy = JsonObject(base + ("start" to JsonObject(start - "accuracyM")))
        expectRoutingError(RoutingErrorCode.INVALID_REQUEST) { parseRouteRequest(missingAccuracy) }

        val unconfirmedStart = JsonObject(start + ("confirmed" to JsonPrimitive(false)))
        val unconfirmed = JsonObject(base + ("start" to unconfirmedStart))
        expectRoutingError(RoutingErrorCode.INVALID_REQUEST) { parseRouteRequest(unconfirmed) }

        val criteria = base["criteria"] as JsonObject
        val missingWishes = JsonObject(base + ("criteria" to JsonObject(criteria - "wishes")))
        expectRoutingError(RoutingErrorCode.INVALID_REQUEST) { parseRouteRequest(missingWishes) }
    }

    @Test
    fun parseRouteRequestDropsUnknownFieldsLikeTsParser() = runTest {
        val base = RoutingJson.parseToJsonElement(
            RoutingJson.encodeToString(RouteRequestV1.serializer(), destinationRequest())
        ) as JsonObject
        val start = base["start"] as JsonObject
        val criteria = base["criteria"] as JsonObject
        val weights = criteria["weights"] as JsonObject
        val profile = base["profile"] as JsonObject
        val destination = base["destination"] as JsonObject
        val withExtras = JsonObject(
            base + mapOf(
                "unknownTop" to JsonPrimitive(1),
                "start" to JsonObject(start + ("unknownStart" to JsonPrimitive(1))),
                "destination" to JsonObject(destination + ("unknownDestination" to JsonPrimitive(1))),
                "criteria" to JsonObject(
                    criteria + mapOf(
                        "unknownCriteria" to JsonPrimitive(1),
                        "weights" to JsonObject(weights + ("unknownWeight" to JsonPrimitive(1)))
                    )
                ),
                "profile" to JsonObject(profile + ("unknownProfile" to JsonPrimitive(1)))
            )
        )
        val parsed = parseRouteRequest(withExtras)
        assertEquals(destinationRequest(), parsed)
        val canonical = canonicalOf(parsed)
        assertFalse(canonical.contains("unknown"), canonical)
    }

    @Test
    fun parseRouteRequestNormalizesHardCriteriaOrder() = runTest {
        val request = destinationRequest(
            criteria = testCriteria(hard = listOf(HardCriterion.AVOID_UNPAVED, HardCriterion.AVOID_FERRIES))
        )
        val json = RoutingJson.encodeToString(RouteRequestV1.serializer(), request)
        val parsed = parseRouteRequest(json)
        assertEquals(
            listOf(HardCriterion.AVOID_FERRIES, HardCriterion.AVOID_UNPAVED),
            parsed.criteria.hard
        )
    }

    @Test
    fun parseRouteRequestAcceptsRoundtripAndManualStart() = runTest {
        val json = RoutingJson.encodeToString(RouteRequestV1.serializer(), roundtripRequest())
        val parsed = parseRouteRequest(json)
        assertTrue(parsed is RouteRequestV1.Roundtrip)
        val manual = destinationRequest(start = testManual(52.52, 13.405))
        val parsedManual = parseRouteRequest(RoutingJson.encodeToString(RouteRequestV1.serializer(), manual))
        assertEquals(LocationSource.MANUAL, parsedManual.start.source)
    }

    @Test
    fun validatedRouteWireShapeIsFlatAndRoundTrips() = runTest {
        val request = destinationRequest()
        val candidate = candidateFor(request)
        val route = validateWithReferenceSha(request, candidate)
        val json = RoutingJson.encodeToString(ValidatedRouteV1.serializer(), route)
        val obj = RoutingJson.parseToJsonElement(json) as JsonObject
        assertTrue("version" in obj)
        assertTrue("geometry" in obj)
        assertTrue("contentHash" in obj)
        assertTrue("validationVersion" in obj)
        assertFalse("candidate" in obj, "TS-Vertrag ist flach, kein verschachteltes candidate-Objekt")
        val decoded = RoutingJson.decodeFromString(ValidatedRouteV1.serializer(), json)
        assertEquals(route.contentHash, decoded.contentHash)
        assertEquals(route.requestHash, decoded.requestHash)
        assertEquals(route.guidanceCapability, decoded.guidanceCapability)
        assertEquals(candidate.geometry, decoded.geometry)
    }

    @Test
    fun validatedRouteRegistersFreshInstancesButNotDeserializedOnes() = runTest {
        val request = destinationRequest()
        val route = validateWithReferenceSha(request)
        assertTrue(isValidatedRoute(route))
        val json = RoutingJson.encodeToString(ValidatedRouteV1.serializer(), route)
        val decoded = RoutingJson.decodeFromString(ValidatedRouteV1.serializer(), json)
        assertFalse(isValidatedRoute(decoded))
        assertNotEquals(decoded, route)
    }

    @Test
    fun validatedRouteRestoreRejectsWrongVersionAndGuidance() = runTest {
        val route = validateWithReferenceSha(destinationRequest())
        val json = RoutingJson.encodeToString(ValidatedRouteV1.serializer(), route)
        val wrongVersion = json.replace("\"validationVersion\":1", "\"validationVersion\":2")
        assertFailsWith<Exception> {
            RoutingJson.decodeFromString(ValidatedRouteV1.serializer(), wrongVersion)
        }
        val wrongGuidance = json.replace("\"guidanceCapability\":\"track\"", "\"guidanceCapability\":\"turn_by_turn\"")
        assertFailsWith<Exception> {
            RoutingJson.decodeFromString(ValidatedRouteV1.serializer(), wrongGuidance)
        }
    }

    @Test
    fun requestWithCriteriaFindingUsesWireCriterion() {
        val finding = CriteriaFinding("avoid_ferries", FindingStatus.SATISFIED, "test")
        assertEquals("avoid_ferries", finding.criterion)
    }

    @Test
    fun requestWithInvalidCriteriaThrowsInInit() {
        assertFailsWith<IllegalArgumentException> {
            CriteriaV1(
                hard = listOf(HardCriterion.AVOID_FERRIES, HardCriterion.AVOID_UNPAVED, HardCriterion.AVOID_FERRIES),
                wishes = "",
                weights = CriteriaWeightsV1(0.0, 0.0, 0.0)
            )
        }
        assertFailsWith<IllegalArgumentException> {
            testCriteria(gifts = "x".repeat(2001))
        }
    }

    @Suppress("unused")
    private fun unusedJsonElementRef(element: JsonElement): JsonElement = element
}

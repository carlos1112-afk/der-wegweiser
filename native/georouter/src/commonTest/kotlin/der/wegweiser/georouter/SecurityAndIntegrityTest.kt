package der.wegweiser.georouter

import der.wegweiser.georouter.archive.ArchiveSerializer
import der.wegweiser.georouter.contracts.NavigationSessionV1
import der.wegweiser.georouter.contracts.RoutingError
import der.wegweiser.georouter.contracts.RoutingErrorCode
import der.wegweiser.georouter.contracts.RoutingJson
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.offline.isValidPackageId
import der.wegweiser.georouter.offline.manifestSigningPayload
import der.wegweiser.georouter.validation.RouteValidator
import der.wegweiser.georouter.validation.ValidatedRouteRegistry
import der.wegweiser.georouter.validation.isValidatedRoute
import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SecurityAndIntegrityTest {

    @Test
    fun packageIdsRejectPathTraversalAndInvalidCharacters() {
        assertTrue(isValidPackageId("berlin-2026_v1"))
        assertTrue(isValidPackageId("DE_BY_01"))
        for (bad in listOf("", ".", "..", "../active", "a/b", "a\\b", "a..b", "id with space", "id\u0000", "x".repeat(129))) {
            assertFalse(isValidPackageId(bad), "id should be rejected: $bad")
        }
    }

    @Test
    fun manifestSigningPayloadExcludesSignatureAndIsCanonical() {
        val a = """{"version":1,"signature":"abc","packages":[]}"""
        val b = """{"version":1,"signature":"xyz","packages":[]}"""
        assertEquals("""{"packages":[],"version":1}""", manifestSigningPayload(a))
        assertEquals(manifestSigningPayload(a), manifestSigningPayload(b))
        assertTrue(manifestSigningPayload(a) != manifestSigningPayload("""{"version":2,"signature":"abc","packages":[]}"""))
    }

    @Test
    fun registryIsBoundedAndEvictsOldestEntries() = runTest {
        ValidatedRouteRegistry.clear()
        val first = validateWithReferenceSha(destinationRequest(requestId = "reg-0"))
        assertTrue(isValidatedRoute(first))
        for (i in 1..ValidatedRouteRegistry.MAX_ENTRIES) {
            validateWithReferenceSha(destinationRequest(requestId = "reg-$i"))
        }
        assertEquals(ValidatedRouteRegistry.MAX_ENTRIES, ValidatedRouteRegistry.size())
        assertFalse(isValidatedRoute(first), "oldest route must be evicted")
        val newest = validateWithReferenceSha(destinationRequest(requestId = "reg-newest"))
        assertTrue(isValidatedRoute(newest))
        ValidatedRouteRegistry.unregister(newest)
        assertFalse(isValidatedRoute(newest))
        ValidatedRouteRegistry.clear()
    }

    @Test
    fun archiveRouteWithoutRevalidationStaysUnregistered() = runTest {
        val request = destinationRequest()
        val route = validateWithReferenceSha(request)
        val json = ArchiveSerializer.serializeRoute(route)

        val hashOnly = ArchiveSerializer.deserializeRoute(json).getOrThrow()
        assertFalse(isValidatedRoute(hashOnly), "hash-only load must not grant guidance")

        val revalidated = ArchiveSerializer.deserializeRoute(json, request).getOrThrow()
        assertTrue(isValidatedRoute(revalidated), "revalidated archive route must be registered")
        assertEquals(route.contentHash, revalidated.contentHash)
        assertEquals(route.requestHash, revalidated.requestHash)

        val wrongRequest = destinationRequest(requestId = "other-request")
        val mismatch = ArchiveSerializer.deserializeRoute(json, wrongRequest)
        assertTrue(mismatch.isFailure)
        assertEquals(RoutingErrorCode.ROUTE_INVALID, (mismatch.exceptionOrNull() as RoutingError).code)
    }

    @Test
    fun archiveRejectsTamperedContent() = runTest {
        val request = destinationRequest()
        val route = validateWithReferenceSha(request)
        val json = ArchiveSerializer.serializeRoute(route)
        val tampered = json.replace("\"lat\":52.53", "\"lat\":52.531")
        val loaded = ArchiveSerializer.deserializeRoute(tampered)
        assertTrue(loaded.isFailure)
        assertEquals(RoutingErrorCode.ROUTE_INVALID, (loaded.exceptionOrNull() as RoutingError).code)
        assertTrue(ArchiveSerializer.deserializeRoute(tampered, request).isFailure)
    }

    @Test
    fun sessionDeserializationRevalidatesOriginalRouteAndHashesConnector() = runTest {
        val request = destinationRequest(mandatoryStops = listOf(der.wegweiser.georouter.contracts.Coordinate(52.525, 13.405)))
        val route = validateWithReferenceSha(request)
        val connector = validateWithReferenceSha(
            destinationRequest(requestId = "connector-1", destination = der.wegweiser.georouter.contracts.Coordinate(52.525, 13.405))
        )
        val session = NavigationSessionV1(
            version = 1,
            sessionId = "session-archive",
            originalRequest = request,
            originalRoute = route,
            connector = connector,
            progressM = 10.0,
            reachedMandatoryStopIndices = listOf(0),
            lastPosition = null,
            packageVersion = "2026.12"
        )
        val json = ArchiveSerializer.serializeSession(session)
        val restored = ArchiveSerializer.deserializeSession(json).getOrThrow()
        assertTrue(isValidatedRoute(restored.originalRoute), "session route must be re-registered")
        assertEquals(route.contentHash, restored.originalRoute.contentHash)
        assertEquals(connector.contentHash, restored.connector?.contentHash)

        val tamperedOriginal = json.replace("\"lat\":52.53", "\"lat\":52.531")
        val failedOriginal = ArchiveSerializer.deserializeSession(tamperedOriginal)
        assertTrue(failedOriginal.isFailure)
        assertEquals(RoutingErrorCode.ROUTE_INVALID, (failedOriginal.exceptionOrNull() as RoutingError).code)

        val tamperedConnector = json.replace(connector.contentHash, "0".repeat(64))
        val failedConnector = ArchiveSerializer.deserializeSession(tamperedConnector)
        assertTrue(failedConnector.isFailure)
        assertEquals(RoutingErrorCode.ROUTE_INVALID, (failedConnector.exceptionOrNull() as RoutingError).code)
    }

    @Test
    fun verifyIntegrityRejectsMismatchedHash() = runTest {
        val route = validateWithReferenceSha(destinationRequest())
        assertTrue(RouteValidator.verifyIntegrity(route))
        val json = RoutingJson.encodeToString(ValidatedRouteV1.serializer(), route)
        val forged = json.replace(route.contentHash, "f".repeat(64))
        val decoded = RoutingJson.decodeFromString(ValidatedRouteV1.serializer(), forged)
        assertFalse(RouteValidator.verifyIntegrity(decoded))
    }
}

package der.wegweiser.georouter

import der.wegweiser.georouter.contracts.RouteCandidateV1
import der.wegweiser.georouter.contracts.RoutingJson
import der.wegweiser.georouter.validation.PureSha256
import der.wegweiser.georouter.validation.RouteValidator
import der.wegweiser.georouter.validation.canonicalOf
import der.wegweiser.georouter.validation.parseRouteRequest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Liest dieselbe Vektordatei wie functions/tests/routingHashVectors.test.ts. */
class SharedHashVectorsTest {

    @Test
    fun canonicalAndValidationHashesMatchSharedTsVectors() = runTest {
        val path = System.getProperty("routingHashVectors")
            ?: error("routingHashVectors system property not configured")
        val root = RoutingJson.parseToJsonElement(File(path).readText()) as JsonObject
        val vectors = root["vectors"] as JsonArray
        assertTrue(vectors.isNotEmpty(), "shared hash vectors must not be empty")
        for (vector in vectors) {
            val obj = vector as JsonObject
            val name = (obj["name"] as JsonPrimitive).content
            val expectedRequestCanonical = (obj["expectedRequestCanonical"] as JsonPrimitive).content
            val expectedRequestHash = (obj["expectedRequestHash"] as JsonPrimitive).content
            val expectedContentCanonical = (obj["expectedContentCanonical"] as JsonPrimitive).content
            val expectedContentHash = (obj["expectedContentHash"] as JsonPrimitive).content

            val request = parseRouteRequest(obj.getValue("requestJson"))
            val requestCanonical = canonicalOf(request)
            assertEquals(expectedRequestCanonical, requestCanonical, "$name request canonical JSON")
            assertEquals(expectedRequestHash, PureSha256.hashHex(requestCanonical), "$name request hash")

            val candidate = RoutingJson.decodeFromJsonElement(
                RouteCandidateV1.serializer(),
                obj.getValue("candidateJson")
            )
            val contentCanonical = canonicalOf(candidate)
            assertEquals(expectedContentCanonical, contentCanonical, "$name candidate canonical JSON")
            assertEquals(expectedContentHash, PureSha256.hashHex(contentCanonical), "$name content hash")

            val validated = RouteValidator.validate(request, candidate, PureSha256::hashHex)
            assertEquals(expectedRequestHash, validated.requestHash, "$name validated request hash")
            assertEquals(expectedContentHash, validated.contentHash, "$name validated content hash")
        }
    }
}

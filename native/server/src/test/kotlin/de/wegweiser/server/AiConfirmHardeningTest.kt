package de.wegweiser.server

import de.wegweiser.core.ai.SchemaSafeOrchestrator
import de.wegweiser.core.ai.StubAiProvider
import de.wegweiser.server.ai.InMemoryPendingProposalStore
import de.wegweiser.server.routes.aiRoutes
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A4/A12: TTL, Nutzerbindung, fehlende Identität. Identität hier per Header steuerbar. */
class AiConfirmHardeningTest {
    private val payload = """{"candidateIds":["c1"],"rationale":"shortest valid candidate"}"""

    private fun proposeBody(jobId: String) =
        """{"jobId":"$jobId","schemaName":"route_plan_v1","contextJson":"ok"}"""

    private fun confirmBody(jobId: String) =
        """{"jobId":"$jobId","schemaName":"route_plan_v1","payloadJson":${kotlinx.serialization.json.JsonPrimitive(payload)},"modelId":"stub-local","providerId":"stub","confirmedByUser":true}"""

    @Test
    fun expiredProposalIsRejected() = testApplication {
        var now = 0L
        val store = InMemoryPendingProposalStore { now }
        application {
            install(ContentNegotiation) { json() }
            routing {
                aiRoutes(
                    SchemaSafeOrchestrator(StubAiProvider()),
                    store,
                    identity = { it.request.headers["X-Dev-User"] },
                    ttlMillis = 1_000,
                )
            }
        }
        val jobId = "exp-${System.nanoTime()}"
        val propose = client.post("/v1/ai/propose") {
            contentType(ContentType.Application.Json); header("X-Dev-User", "alice"); setBody(proposeBody(jobId))
        }
        assertEquals(HttpStatusCode.OK, propose.status)
        now = 2_000 // TTL überschritten
        val confirm = client.post("/v1/ai/confirm") {
            contentType(ContentType.Application.Json); header("X-Dev-User", "alice"); setBody(confirmBody(jobId))
        }
        assertEquals(HttpStatusCode.Forbidden, confirm.status)
        assertTrue(confirm.bodyAsText().contains("unknown_proposal"), confirm.bodyAsText())
    }

    @Test
    fun foreignUserIsRejected() = testApplication {
        application {
            install(ContentNegotiation) { json() }
            routing {
                aiRoutes(SchemaSafeOrchestrator(StubAiProvider()), identity = { it.request.headers["X-Dev-User"] })
            }
        }
        val jobId = "usr-${System.nanoTime()}"
        val propose = client.post("/v1/ai/propose") {
            contentType(ContentType.Application.Json); header("X-Dev-User", "alice"); setBody(proposeBody(jobId))
        }
        assertEquals(HttpStatusCode.OK, propose.status)
        val confirm = client.post("/v1/ai/confirm") {
            contentType(ContentType.Application.Json); header("X-Dev-User", "bob"); setBody(confirmBody(jobId))
        }
        assertEquals(HttpStatusCode.Forbidden, confirm.status)
        assertTrue(confirm.bodyAsText().contains("unknown_proposal"), confirm.bodyAsText())
    }

    @Test
    fun missingIdentityIsRejected() = testApplication {
        application {
            install(ContentNegotiation) { json() }
            routing {
                aiRoutes(SchemaSafeOrchestrator(StubAiProvider()), identity = { it.request.headers["X-Dev-User"] })
            }
        }
        val propose = client.post("/v1/ai/propose") {
            contentType(ContentType.Application.Json); setBody(proposeBody("noid"))
        }
        assertEquals(HttpStatusCode.Forbidden, propose.status)
        assertTrue(propose.bodyAsText().contains("identity_required"), propose.bodyAsText())
    }
}
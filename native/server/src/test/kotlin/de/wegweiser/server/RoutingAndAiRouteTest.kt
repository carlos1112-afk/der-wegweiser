package de.wegweiser.server

import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RoutingAndAiRouteTest {
    @Test
    fun routePlanFailsClosedWithoutEngines() = testApplication {
        application { module() }
        val response = client.post("/v1/route/plan") {
            contentType(ContentType.Application.Json)
            setBody(
                """
                {"originLat":52.52,"originLon":13.40,"destinationLat":52.53,"destinationLon":13.41,"profileId":"bicycle"}
                """.trimIndent(),
            )
        }
        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        val body = response.bodyAsText()
        assertTrue(
            body.contains("all_engines_failed") || body.contains("no_engines") || body.contains("not_configured"),
            body,
        )
    }

    @Test
    fun aiConfirmRequiresExactStoredProposalAndAcceptsOnlyOnce() = testApplication {
        application { module() }

        val jobId = "stored-proposal-${System.nanoTime()}"
        val payload = """{"candidateIds":["c1"],"rationale":"shortest valid candidate"}"""
        val propose = client.post("/v1/ai/propose") {
            contentType(ContentType.Application.Json)
            setBody(
                """{"jobId":"$jobId","schemaName":"route_plan_v1","contextJson":"ok"}""",
            )
        }
        assertEquals(HttpStatusCode.OK, propose.status)
        val proposeBody = propose.bodyAsText()
        assertTrue(proposeBody.contains("proposal"), proposeBody)
        assertTrue(proposeBody.contains("shortest valid candidate"), proposeBody)
        assertTrue(proposeBody.contains("stub-local"), proposeBody)

        suspend fun confirm(payloadJson: String, confirmedByUser: Boolean) = client.post("/v1/ai/confirm") {
            contentType(ContentType.Application.Json)
            setBody(
                """{"jobId":"$jobId","schemaName":"route_plan_v1","payloadJson":${kotlinx.serialization.json.JsonPrimitive(payloadJson)},"modelId":"stub-local","providerId":"stub","confirmedByUser":$confirmedByUser}""",
            )
        }

        val invented = confirm("""{"candidateIds":["c2"],"rationale":"invented"}""", true)
        assertEquals(HttpStatusCode.Forbidden, invented.status)
        assertTrue(invented.bodyAsText().contains("unknown_proposal"), invented.bodyAsText())

        val unconfirmed = confirm(payload, false)
        assertEquals(HttpStatusCode.Forbidden, unconfirmed.status)
        assertTrue(unconfirmed.bodyAsText().contains("human_confirmation_required"), unconfirmed.bodyAsText())

        val accepted = confirm(payload, true)
        assertEquals(HttpStatusCode.OK, accepted.status)
        assertTrue(accepted.bodyAsText().contains("\"accepted\": true"), accepted.bodyAsText())

        val acceptedAgain = confirm(payload, true)
        assertEquals(HttpStatusCode.Forbidden, acceptedAgain.status)
        assertTrue(acceptedAgain.bodyAsText().contains("unknown_proposal"), acceptedAgain.bodyAsText())
    }

    @Test
    fun aiProposeStubAndConfirmGate() = testApplication {
        application { module() }
        val propose = client.post("/v1/ai/propose") {
            contentType(ContentType.Application.Json)
            setBody(
                """{"jobId":"j1","schemaName":"route_plan_v1","contextJson":"{\"note\":\"ok\"}"}""",
            )
        }
        assertEquals(HttpStatusCode.OK, propose.status)
        val pBody = propose.bodyAsText()
        assertTrue(pBody.contains("requiresHumanConfirm") || pBody.contains("proposal"), pBody)

        val deny = client.post("/v1/ai/confirm") {
            contentType(ContentType.Application.Json)
            setBody(
                """
                {"jobId":"j1","schemaName":"route_plan_v1","payloadJson":"{\"candidateIds\":[\"c1\"],\"rationale\":\"x\"}",
                 "modelId":"stub-local","providerId":"stub","confirmedByUser":false}
                """.trimIndent(),
            )
        }
        assertEquals(HttpStatusCode.Forbidden, deny.status)

        val health = client.get("/health")
        assertEquals(HttpStatusCode.OK, health.status)
    }
}

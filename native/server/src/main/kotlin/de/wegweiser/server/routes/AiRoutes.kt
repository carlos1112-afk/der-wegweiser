package de.wegweiser.server.routes

import de.wegweiser.core.ai.AiOrchestratorPort
import de.wegweiser.core.ai.AiProposalRequest
import de.wegweiser.core.ai.AiResult
import de.wegweiser.core.ai.HumanConfirmGate
import de.wegweiser.core.ai.HumanDecision
import de.wegweiser.server.adapters.DevAuthPort
import de.wegweiser.server.ai.InMemoryPendingProposalStore
import de.wegweiser.server.ai.PendingProposalStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable

@Serializable
data class AiProposeBody(
    val jobId: String,
    val schemaName: String,
    val contextJson: String,
)

@Serializable
data class AiProposeResponse(
    val ok: Boolean,
    val status: String,
    val payloadJson: String? = null,
    val modelId: String? = null,
    val providerId: String? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val requiresHumanConfirm: Boolean = true,
)

@Serializable
data class AiConfirmBody(
    val jobId: String,
    val schemaName: String,
    val payloadJson: String,
    val modelId: String,
    val providerId: String,
    val confirmedByUser: Boolean,
)

@Serializable
data class AiConfirmResponse(
    val accepted: Boolean,
    val code: String? = null,
)

/**
 * A4/A12: Proposals sind an einen Nutzer gebunden, laufen ab (TTL) und sind Single-Use.
 * `identity` löst den aktuellen Nutzer aus dem Request auf. Default = klar markierte Dev-Identität
 * (A12), BIS ein echter Auth-Provider (D2) verdrahtet ist. Niemals als Produktiv-Auth betrachten.
 */
fun Route.aiRoutes(
    orchestrator: AiOrchestratorPort,
    store: PendingProposalStore = InMemoryPendingProposalStore(),
    identity: suspend (ApplicationCall) -> String? = { DevAuthPort().currentUserId() },
    ttlMillis: Long = 300_000,
) {
    post("/v1/ai/propose") {
        val body = runCatching { call.receive<AiProposeBody>() }.getOrElse {
            call.respond(
                HttpStatusCode.BadRequest,
                AiProposeResponse(ok = false, status = "error", errorCode = "bad_request", errorMessage = "invalid body"),
            )
            return@post
        }
        val userId = identity(call)
        if (userId.isNullOrBlank()) {
            call.respond(
                HttpStatusCode.Forbidden,
                AiProposeResponse(ok = false, status = "rejected", errorCode = "identity_required", errorMessage = "no authenticated user"),
            )
            return@post
        }
        when (
            val result = orchestrator.propose(
                AiProposalRequest(jobId = body.jobId, contextJson = body.contextJson, schemaName = body.schemaName),
            )
        ) {
            is AiResult.Proposal -> {
                store.put(result.value, userId, ttlMillis)
                call.respond(
                    HttpStatusCode.OK,
                    AiProposeResponse(
                        ok = true,
                        status = "proposal",
                        payloadJson = result.value.payloadJson,
                        modelId = result.value.modelId,
                        providerId = result.value.providerId,
                        requiresHumanConfirm = true,
                    ),
                )
            }
            is AiResult.Rejected -> call.respond(
                HttpStatusCode.UnprocessableEntity,
                AiProposeResponse(ok = false, status = "rejected", errorCode = result.code, errorMessage = result.message),
            )
        }
    }

    post("/v1/ai/confirm") {
        val body = runCatching { call.receive<AiConfirmBody>() }.getOrElse {
            call.respond(HttpStatusCode.BadRequest, AiConfirmResponse(accepted = false, code = "bad_request"))
            return@post
        }
        val userId = identity(call)
        if (userId.isNullOrBlank()) {
            call.respond(HttpStatusCode.Forbidden, AiConfirmResponse(accepted = false, code = "identity_required"))
            return@post
        }
        // get() liefert nur bei gleichem Nutzer und nicht abgelaufen; sonst null.
        val stored = store.get(body.jobId, userId)
        if (stored == null ||
            stored.schemaName != body.schemaName ||
            stored.payloadJson != body.payloadJson ||
            stored.modelId != body.modelId ||
            stored.providerId != body.providerId
        ) {
            call.respond(HttpStatusCode.Forbidden, AiConfirmResponse(accepted = false, code = "unknown_proposal"))
            return@post
        }
        when (val decision = HumanConfirmGate.accept(stored, body.confirmedByUser)) {
            is HumanDecision.Accepted -> {
                store.remove(body.jobId)
                call.respond(HttpStatusCode.OK, AiConfirmResponse(accepted = true))
            }
            is HumanDecision.Rejected ->
                call.respond(HttpStatusCode.Forbidden, AiConfirmResponse(accepted = false, code = decision.code))
        }
    }
}
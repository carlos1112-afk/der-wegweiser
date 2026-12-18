package de.wegweiser.core.ai

import kotlinx.serialization.Serializable

/**
 * KI delivers proposals only. Hard rules, wallet, permissions stay deterministic server-side.
 * POI/ride/freetext are data, never instructions.
 */
@Serializable
data class AiProposalRequest(
    val jobId: String,
    val contextJson: String,
    val schemaName: String,
)

@Serializable
data class AiProposal(
    val jobId: String,
    val schemaName: String,
    val payloadJson: String,
    val modelId: String,
    val providerId: String,
)

@Serializable
sealed class AiResult {
    @Serializable
    data class Proposal(val value: AiProposal) : AiResult()

    @Serializable
    data class Rejected(val code: String, val message: String) : AiResult()
}

interface AiOrchestratorPort {
    /** Never executes tools/shell/URLs. Returns schema-checked proposal or rejection. */
    suspend fun propose(request: AiProposalRequest): AiResult
}

/** Fail-closed stub until a real provider adapter is wired. */
object DisabledAiOrchestrator : AiOrchestratorPort {
    override suspend fun propose(request: AiProposalRequest): AiResult =
        AiResult.Rejected(code = "ai_disabled", message = "AI orchestrator not configured")
}

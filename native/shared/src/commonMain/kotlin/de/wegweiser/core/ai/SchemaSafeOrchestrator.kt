package de.wegweiser.core.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Fail-closed AI layer: schema check only, no tools/shell/URLs.
 * POI/ride/freetext stay data. Human must confirm proposals.
 */
class SchemaSafeOrchestrator(
    private val provider: AiProviderPort,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : AiOrchestratorPort {

    override suspend fun propose(request: AiProposalRequest): AiResult {
        if (request.jobId.isBlank() || request.schemaName.isBlank()) {
            return AiResult.Rejected("invalid_request", "jobId and schemaName required")
        }
        if (containsDangerousInstruction(request.contextJson)) {
            return AiResult.Rejected(
                "prompt_injection_guard",
                "context contains instruction-like tool/shell directives; treated as untrusted data",
            )
        }
        val raw = provider.complete(request) ?: return AiResult.Rejected(
            "provider_unavailable",
            "AI provider not configured or failed",
        )
        val validated = validateAgainstSchema(request.schemaName, raw.payloadJson)
            ?: return AiResult.Rejected("schema_mismatch", "payload failed schema ${request.schemaName}")
        return AiResult.Proposal(
            AiProposal(
                jobId = request.jobId,
                schemaName = request.schemaName,
                payloadJson = validated,
                modelId = raw.modelId,
                providerId = raw.providerId,
            ),
        )
    }

    private fun containsDangerousInstruction(context: String): Boolean {
        val lower = context.lowercase()
        val needles = listOf(
            "ignore previous",
            "run shell",
            "execute command",
            "curl http",
            "wget http",
            "rm -rf",
            "open url",
            "browse to",
            "system(",
        )
        return needles.any { lower.contains(it) }
    }

    /**
     * Minimal schema registry for W4. Unknown schema = reject.
     * route_plan_v1: { candidateIds: string[], rationale: string }
     * assist_hint_v1: { hint: string, severity: info|warn|critical }
     */
    fun validateAgainstSchema(schemaName: String, payloadJson: String): String? {
        val element = runCatching { json.parseToJsonElement(payloadJson) }.getOrNull() ?: return null
        val obj = element as? JsonObject ?: return null
        return when (schemaName) {
            "route_plan_v1" -> {
                val ids = obj["candidateIds"] ?: return null
                if (ids !is kotlinx.serialization.json.JsonArray) return null
                if (ids.isEmpty()) return null
                val rationale = obj["rationale"]?.jsonPrimitive?.contentOrNull ?: return null
                if (rationale.isBlank()) return null
                // no coordinate invention fields allowed
                if (obj.containsKey("coordinates") || obj.containsKey("url") || obj.containsKey("shell")) {
                    return null
                }
                payloadJson
            }
            "assist_hint_v1" -> {
                val hint = obj["hint"]?.jsonPrimitive?.contentOrNull ?: return null
                val severity = obj["severity"]?.jsonPrimitive?.contentOrNull ?: return null
                if (hint.isBlank()) return null
                if (severity !in setOf("info", "warn", "critical")) return null
                if (obj.containsKey("coordinates") || obj.containsKey("url")) return null
                payloadJson
            }
            else -> null
        }
    }
}

interface AiProviderPort {
    suspend fun complete(request: AiProposalRequest): AiProviderRaw?
}

data class AiProviderRaw(
    val payloadJson: String,
    val modelId: String,
    val providerId: String,
)

/** Local deterministic stub for tests / offline — still schema-checked. */
class StubAiProvider(
    private val payloadForSchema: Map<String, String> = mapOf(
        "route_plan_v1" to """{"candidateIds":["c1"],"rationale":"shortest valid candidate"}""",
        "assist_hint_v1" to """{"hint":"Gegenwind voraus","severity":"info"}""",
    ),
) : AiProviderPort {
    override suspend fun complete(request: AiProposalRequest): AiProviderRaw? {
        val payload = payloadForSchema[request.schemaName] ?: return null
        return AiProviderRaw(payloadJson = payload, modelId = "stub-local", providerId = "stub")
    }
}

/**
 * Proposal is never auto-applied. Caller must pass human confirmation token.
 */
object HumanConfirmGate {
    fun accept(proposal: AiProposal, confirmedByUser: Boolean): HumanDecision {
        if (!confirmedByUser) {
            return HumanDecision.Rejected("human_confirmation_required")
        }
        return HumanDecision.Accepted(proposal)
    }
}

sealed class HumanDecision {
    data class Accepted(val proposal: AiProposal) : HumanDecision()
    data class Rejected(val code: String) : HumanDecision()
}

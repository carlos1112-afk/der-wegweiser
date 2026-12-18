package de.wegweiser.server.ai

import de.wegweiser.core.ai.AiProposal

/**
 * A4: Pending-Proposals mit Ablauf (TTL), Nutzerbindung und Single-Use.
 * Prozesslokal; ein persistenter Adapter kann hinter diesem Port ersetzt werden.
 */
interface PendingProposalStore {
    fun put(proposal: AiProposal, userId: String, ttlMillis: Long)
    /** Liefert nur, wenn nicht abgelaufen UND derselbe Nutzer; sonst null. */
    fun get(jobId: String, userId: String): AiProposal?
    fun remove(jobId: String)
}

class InMemoryPendingProposalStore(
    private val now: () -> Long = System::currentTimeMillis,
) : PendingProposalStore {
    private data class Entry(val proposal: AiProposal, val userId: String, val expiresAt: Long)
    private val map = java.util.concurrent.ConcurrentHashMap<String, Entry>()

    override fun put(proposal: AiProposal, userId: String, ttlMillis: Long) {
        map[proposal.jobId] = Entry(proposal, userId, now() + ttlMillis)
    }

    override fun get(jobId: String, userId: String): AiProposal? {
        val e = map[jobId] ?: return null
        if (now() > e.expiresAt) { map.remove(jobId); return null }
        if (e.userId != userId) return null
        return e.proposal
    }

    override fun remove(jobId: String) { map.remove(jobId) }
}

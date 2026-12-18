package de.wegweiser.core.wallet

import kotlinx.serialization.Serializable

/**
 * Client must never mint balance. All mutations go through a server-side ledger
 * with idempotency keys (see GAMIFICATION_REALITY_AND_ROADMAP.md).
 */
@Serializable
enum class LedgerEntryType {
    earn,
    spend,
    reserve,
    release,
    refund,
    correction,
}

@Serializable
data class WalletBalance(
    val available: Long,
    val reserved: Long,
) {
    init {
        require(available >= 0) { "available must be >= 0" }
        require(reserved >= 0) { "reserved must be >= 0" }
    }

    val total: Long get() = available + reserved
}

@Serializable
data class LedgerEntry(
    val id: String,
    val userId: String,
    val type: LedgerEntryType,
    val amount: Long,
    val reason: String,
    val source: String,
    val idempotencyKey: String,
    val referenceId: String? = null,
    val createdAtEpochMs: Long,
) {
    init {
        require(amount != 0L) { "ledger amount must be non-zero" }
        require(idempotencyKey.isNotBlank()) { "idempotencyKey required" }
    }
}

/** Port — implementations live outside commonMain (server/Firebase adapter). */
interface LedgerRepository {
    suspend fun getBalance(userId: String): WalletBalance
    suspend fun append(entry: LedgerEntry): LedgerAppendResult
}

@Serializable
sealed class LedgerAppendResult {
    @Serializable
    data class Applied(val balance: WalletBalance, val entryId: String) : LedgerAppendResult()

    @Serializable
    data class Duplicate(val existingEntryId: String, val balance: WalletBalance) : LedgerAppendResult()

    @Serializable
    data class Rejected(val code: String, val message: String) : LedgerAppendResult()
}

/** In-memory fail-closed ledger for unit tests — not production storage. */
class InMemoryLedgerRepository : LedgerRepository {
    private val balances = mutableMapOf<String, WalletBalance>()
    private val byIdempotency = mutableMapOf<String, LedgerEntry>()
    private val entries = mutableListOf<LedgerEntry>()

    override suspend fun getBalance(userId: String): WalletBalance =
        balances[userId] ?: WalletBalance(0, 0)

    override suspend fun append(entry: LedgerEntry): LedgerAppendResult {
        byIdempotency[entry.idempotencyKey]?.let { existing ->
            return LedgerAppendResult.Duplicate(existing.id, getBalance(entry.userId))
        }

        val current = getBalance(entry.userId)
        val next = when (entry.type) {
            LedgerEntryType.earn, LedgerEntryType.refund, LedgerEntryType.release -> {
                val add = entry.amount
                if (add < 0) return LedgerAppendResult.Rejected("negative_earn", "earn amount must be positive")
                if (entry.type == LedgerEntryType.release) {
                    if (current.reserved < add) {
                        return LedgerAppendResult.Rejected("insufficient_reserved", "not enough reserved")
                    }
                    current.copy(
                        available = current.available + add,
                        reserved = current.reserved - add,
                    )
                } else {
                    current.copy(available = current.available + add)
                }
            }
            LedgerEntryType.spend -> {
                val cost = kotlin.math.abs(entry.amount)
                if (current.available < cost) {
                    return LedgerAppendResult.Rejected("insufficient_funds", "not enough available balance")
                }
                current.copy(available = current.available - cost)
            }
            LedgerEntryType.reserve -> {
                val cost = kotlin.math.abs(entry.amount)
                if (current.available < cost) {
                    return LedgerAppendResult.Rejected("insufficient_funds", "not enough available to reserve")
                }
                current.copy(available = current.available - cost, reserved = current.reserved + cost)
            }
            LedgerEntryType.correction -> {
                // explicit signed correction on available only
                val nextAvailable = current.available + entry.amount
                if (nextAvailable < 0) {
                    return LedgerAppendResult.Rejected("correction_underflow", "correction would go negative")
                }
                current.copy(available = nextAvailable)
            }
        }

        entries += entry
        byIdempotency[entry.idempotencyKey] = entry
        balances[entry.userId] = next
        return LedgerAppendResult.Applied(next, entry.id)
    }

    fun allEntries(): List<LedgerEntry> = entries.toList()
}

/**
 * Server-side writer. The client never books. External payout sources stay closed
 * until a non-blank evidence id is supplied (provider/compliance proof, not a client claim).
 */
class ServerLedgerWriter(
    private val ledger: LedgerRepository,
) {
    suspend fun append(
        entry: LedgerEntry,
        actor: String,
        externalEvidenceId: String? = null,
    ): LedgerAppendResult {
        if (actor != "server") {
            return LedgerAppendResult.Rejected("client_booking_forbidden", "only the server may book")
        }
        val external = entry.source.startsWith("ads:") ||
            entry.source.startsWith("offerwall:") ||
            entry.source.startsWith("store:") ||
            entry.source.startsWith("partner:")
        if (external && externalEvidenceId.isNullOrBlank()) {
            return LedgerAppendResult.Rejected("external_source_unproven", "external source needs evidence")
        }
        return ledger.append(entry)
    }
}

package de.wegweiser.server.db

import de.wegweiser.core.wallet.LedgerAppendResult
import de.wegweiser.core.wallet.LedgerEntry
import de.wegweiser.core.wallet.LedgerEntryType
import de.wegweiser.core.wallet.LedgerRepository
import de.wegweiser.core.wallet.WalletBalance
import java.sql.Connection
import javax.sql.DataSource

/**
 * Server book. Same fail-closed rules as the in-memory double, but the row is the evidence.
 * Not a payout provider. External-source proof stays in ServerLedgerWriter.
 */
class PostgresLedgerRepository(
    private val dataSource: DataSource,
) : LedgerRepository {
    fun migrate() {
        dataSource.connection.use { conn ->
            conn.createStatement().use { st ->
                st.executeUpdate(
                    """
                    CREATE TABLE IF NOT EXISTS ledger_entries (
                      id text PRIMARY KEY,
                      user_id text NOT NULL,
                      type text NOT NULL,
                      amount bigint NOT NULL,
                      reason text NOT NULL,
                      source text NOT NULL,
                      idempotency_key text NOT NULL UNIQUE,
                      reference_id text,
                      created_at_epoch_ms bigint NOT NULL
                    )
                    """.trimIndent(),
                )
                st.executeUpdate(
                    """
                    CREATE TABLE IF NOT EXISTS wallet_balances (
                      user_id text PRIMARY KEY,
                      available bigint NOT NULL,
                      reserved bigint NOT NULL
                    )
                    """.trimIndent(),
                )
            }
        }
    }

    override suspend fun getBalance(userId: String): WalletBalance =
        dataSource.connection.use { conn -> readBalance(conn, userId) }

    override suspend fun append(entry: LedgerEntry): LedgerAppendResult {
        dataSource.connection.use { conn ->
            conn.autoCommit = false
            try {
                val existing = conn.prepareStatement(
                    "SELECT id FROM ledger_entries WHERE idempotency_key = ?",
                ).use { ps ->
                    ps.setString(1, entry.idempotencyKey)
                    ps.executeQuery().use { rs -> if (rs.next()) rs.getString(1) else null }
                }
                if (existing != null) {
                    conn.rollback()
                    return LedgerAppendResult.Duplicate(existing, readBalance(conn, entry.userId))
                }
                val current = readBalance(conn, entry.userId)
                val next = nextBalance(current, entry) ?: run {
                    conn.rollback()
                    return reasonFor(current, entry)
                }
                conn.prepareStatement(
                    """
                    INSERT INTO ledger_entries
                      (id, user_id, type, amount, reason, source, idempotency_key, reference_id, created_at_epoch_ms)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent(),
                ).use { ps ->
                    ps.setString(1, entry.id)
                    ps.setString(2, entry.userId)
                    ps.setString(3, entry.type.name)
                    ps.setLong(4, entry.amount)
                    ps.setString(5, entry.reason)
                    ps.setString(6, entry.source)
                    ps.setString(7, entry.idempotencyKey)
                    ps.setString(8, entry.referenceId)
                    ps.setLong(9, entry.createdAtEpochMs)
                    ps.executeUpdate()
                }
                conn.prepareStatement(
                    """
                    INSERT INTO wallet_balances (user_id, available, reserved)
                    VALUES (?, ?, ?)
                    ON CONFLICT (user_id) DO UPDATE
                      SET available = EXCLUDED.available, reserved = EXCLUDED.reserved
                    """.trimIndent(),
                ).use { ps ->
                    ps.setString(1, entry.userId)
                    ps.setLong(2, next.available)
                    ps.setLong(3, next.reserved)
                    ps.executeUpdate()
                }
                conn.commit()
                return LedgerAppendResult.Applied(next, entry.id)
            } catch (e: Exception) {
                conn.rollback()
                throw e
            }
        }
    }

    fun countEntries(userId: String): Long =
        dataSource.connection.use { conn ->
            conn.prepareStatement("SELECT count(*) FROM ledger_entries WHERE user_id = ?").use { ps ->
                ps.setString(1, userId)
                ps.executeQuery().use { rs -> if (rs.next()) rs.getLong(1) else 0L }
            }
        }

    private fun readBalance(conn: Connection, userId: String): WalletBalance {
        conn.prepareStatement(
            "SELECT available, reserved FROM wallet_balances WHERE user_id = ?",
        ).use { ps ->
            ps.setString(1, userId)
            ps.executeQuery().use { rs ->
                return if (rs.next()) WalletBalance(rs.getLong(1), rs.getLong(2)) else WalletBalance(0, 0)
            }
        }
    }

    private fun nextBalance(current: WalletBalance, entry: LedgerEntry): WalletBalance? = when (entry.type) {
        LedgerEntryType.earn, LedgerEntryType.refund ->
            if (entry.amount < 0) null else current.copy(available = current.available + entry.amount)
        LedgerEntryType.release ->
            if (entry.amount < 0 || current.reserved < entry.amount) null
            else current.copy(available = current.available + entry.amount, reserved = current.reserved - entry.amount)
        LedgerEntryType.spend -> {
            val cost = kotlin.math.abs(entry.amount)
            if (current.available < cost) null else current.copy(available = current.available - cost)
        }
        LedgerEntryType.reserve -> {
            val cost = kotlin.math.abs(entry.amount)
            if (current.available < cost) null
            else current.copy(available = current.available - cost, reserved = current.reserved + cost)
        }
        LedgerEntryType.correction -> {
            val next = current.available + entry.amount
            if (next < 0) null else current.copy(available = next)
        }
    }

    private fun reasonFor(current: WalletBalance, entry: LedgerEntry): LedgerAppendResult.Rejected = when (entry.type) {
        LedgerEntryType.earn, LedgerEntryType.refund, LedgerEntryType.release ->
            LedgerAppendResult.Rejected("negative_or_unreserved", "ledger rejected signed amount")
        LedgerEntryType.spend, LedgerEntryType.reserve ->
            LedgerAppendResult.Rejected("insufficient_funds", "available=${current.available}")
        LedgerEntryType.correction ->
            LedgerAppendResult.Rejected("correction_underflow", "available=${current.available}")
    }
}

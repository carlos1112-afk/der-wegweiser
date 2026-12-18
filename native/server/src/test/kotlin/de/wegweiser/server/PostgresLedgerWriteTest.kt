package de.wegweiser.server

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import de.wegweiser.core.wallet.LedgerAppendResult
import de.wegweiser.core.wallet.LedgerEntry
import de.wegweiser.core.wallet.LedgerEntryType
import de.wegweiser.core.wallet.ServerLedgerWriter
import de.wegweiser.server.db.PostgresLedgerRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.runBlocking

class PostgresLedgerWriteTest {
    @Test
    fun serverWriteIsReadableAndIdempotent() {
        val url = System.getenv("WEGWEISER_JDBC_URL")
        if (url.isNullOrBlank()) {
            println("SKIP postgres ledger: WEGWEISER_JDBC_URL unset")
            return
        }
        val ds = HikariDataSource(HikariConfig().apply {
            jdbcUrl = url
            username = System.getenv("POSTGRES_USER")
            password = System.getenv("POSTGRES_PASSWORD")
            maximumPoolSize = 2
        })
        try {
            val repo = PostgresLedgerRepository(ds)
            repo.migrate()
            val writer = ServerLedgerWriter(repo)
            val user = "w5-proof-${System.currentTimeMillis()}"
            val first = runBlocking {
                writer.append(entry(user, "e1"), actor = "server")
            }
            assertIs<LedgerAppendResult.Applied>(first)
            val second = runBlocking {
                writer.append(entry(user, "e1"), actor = "server")
            }
            assertIs<LedgerAppendResult.Duplicate>(second)
            val client = runBlocking {
                writer.append(entry(user, "c1"), actor = "client")
            }
            assertIs<LedgerAppendResult.Rejected>(client)
            assertEquals("client_booking_forbidden", client.code)
            assertEquals(1L, repo.countEntries(user))
            val reread = runBlocking { repo.getBalance(user) }
            assertEquals(25L, reread.available)
        } finally {
            ds.close()
        }
    }

    private fun entry(user: String, key: String) = LedgerEntry(
        id = "$user-$key",
        userId = user,
        type = LedgerEntryType.earn,
        amount = 25,
        reason = "w5-proof",
        source = "server:test",
        idempotencyKey = "$user-$key",
        createdAtEpochMs = 1L,
    )
}

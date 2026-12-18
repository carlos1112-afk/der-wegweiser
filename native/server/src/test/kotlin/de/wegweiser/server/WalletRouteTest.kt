package de.wegweiser.server

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import de.wegweiser.core.wallet.InMemoryLedgerRepository
import de.wegweiser.core.wallet.LedgerEntry
import de.wegweiser.core.wallet.LedgerEntryType
import de.wegweiser.core.wallet.ServerLedgerWriter
import de.wegweiser.server.adapters.LedgerWalletAdapter
import de.wegweiser.server.db.PostgresLedgerRepository
import de.wegweiser.server.routes.walletRoutes
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A6: Wallet-Route liest Server-Buchung; 503 ohne DB; 403 ohne Identität. */
class WalletRouteTest {
    private fun entry(user: String, key: String) = LedgerEntry(
        id = "$user-$key", userId = user, type = LedgerEntryType.earn, amount = 25,
        reason = "a6-proof", source = "server:test", idempotencyKey = "$user-$key", createdAtEpochMs = 1L,
    )

    @Test
    fun balanceReflectsServerWrite() = testApplication {
        val ledger = InMemoryLedgerRepository()
        runBlocking { ServerLedgerWriter(ledger).append(entry("alice", "e1"), actor = "server") }
        application {
            install(ContentNegotiation) { json() }
            routing { walletRoutes(LedgerWalletAdapter(ledger), identity = { it.request.headers["X-Dev-User"] }) }
        }
        val resp = client.get("/v1/wallet/balance") { header("X-Dev-User", "alice") }
        assertEquals(HttpStatusCode.OK, resp.status)
        val body = resp.bodyAsText()
        assertTrue(body.replace(" ", "").contains("\"available\":25"), body)
        assertTrue(body.replace(" ", "").contains("\"userId\":\"alice\""), body)
    }

    @Test
    fun notConfiguredIs503() = testApplication {
        application {
            install(ContentNegotiation) { json() }
            routing { walletRoutes(null) }
        }
        val resp = client.get("/v1/wallet/balance")
        assertEquals(HttpStatusCode.ServiceUnavailable, resp.status)
        assertTrue(resp.bodyAsText().contains("wallet_not_configured"), resp.bodyAsText())
    }

    @Test
    fun missingIdentityIs403() = testApplication {
        application {
            install(ContentNegotiation) { json() }
            routing { walletRoutes(LedgerWalletAdapter(InMemoryLedgerRepository()), identity = { it.request.headers["X-Dev-User"] }) }
        }
        val resp = client.get("/v1/wallet/balance")
        assertEquals(HttpStatusCode.Forbidden, resp.status)
        assertTrue(resp.bodyAsText().contains("identity_required"), resp.bodyAsText())
    }

    @Test
    fun postgresBalanceReadsWrittenRow() = testApplication {
        val url = System.getenv("WEGWEISER_JDBC_URL")
        if (url.isNullOrBlank()) {
            println("SKIP postgres wallet route: WEGWEISER_JDBC_URL unset")
            return@testApplication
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
            val user = "a6-route-${System.currentTimeMillis()}"
            runBlocking { ServerLedgerWriter(repo).append(entry(user, "e1"), actor = "server") }
            application {
                install(ContentNegotiation) { json() }
                routing { walletRoutes(LedgerWalletAdapter(repo), identity = { it.request.headers["X-Dev-User"] }) }
            }
            val resp = client.get("/v1/wallet/balance") { header("X-Dev-User", user) }
            assertEquals(HttpStatusCode.OK, resp.status)
            assertTrue(resp.bodyAsText().replace(" ", "").contains("\"available\":25"), resp.bodyAsText())
        } finally {
            ds.close()
        }
    }
}
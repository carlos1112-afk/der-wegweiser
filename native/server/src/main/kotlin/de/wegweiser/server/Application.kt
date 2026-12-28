package de.wegweiser.server

import de.wegweiser.core.ai.SchemaSafeOrchestrator
import de.wegweiser.core.ai.StubAiProvider
import de.wegweiser.server.adapters.ConsentStore
import de.wegweiser.server.adapters.InMemoryConsentStore
import de.wegweiser.server.adapters.LedgerWalletAdapter
import de.wegweiser.server.adapters.PostgresConsentRepository
import de.wegweiser.server.adapters.PostgresConsentStore
import de.wegweiser.server.adapters.PostgresRouteArchive
import de.wegweiser.server.routes.consentRoutes
import de.wegweiser.server.routes.routeArchiveRoutes
import de.wegweiser.server.db.DatabaseConfig
import de.wegweiser.server.db.DatabaseHealth
import de.wegweiser.server.db.PostgresLedgerRepository
import de.wegweiser.server.routes.walletRoutes
import de.wegweiser.server.routes.aiRoutes
import de.wegweiser.server.routes.healthRoutes
import de.wegweiser.server.routes.routingRoutes
import de.wegweiser.server.routing.GeoBRouterAdapter
import de.wegweiser.server.routing.GeoRoutingService
import de.wegweiser.server.routing.GeoValhallaAdapter
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import io.ktor.client.HttpClient
import io.ktor.client.engine.java.Java
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond
import io.ktor.server.routing.routing
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.slf4j.event.Level

@Serializable
data class ErrorBody(val error: String, val message: String)

fun main() {
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    embeddedServer(Netty, port = port, host = "0.0.0.0", module = Application::module)
        .start(wait = true)
}

/**
 * A10: Generische Client-Fehlermeldung; interne Details (SQL, Pfade, cause.message)
 * landen nur im Log, nie in der Antwort.
 */
fun Application.installErrorHandling() {
    install(StatusPages) {
        exception<Throwable> { call, cause ->
            call.application.environment.log.error("Unhandled", cause)
            call.respond(
                HttpStatusCode.InternalServerError,
                ErrorBody(error = "internal", message = "internal server error"),
            )
        }
    }
}

fun Application.module() {
    val dbConfig = DatabaseConfig.fromEnv()
    val dbHealth = DatabaseHealth(dbConfig)

    val http = HttpClient(Java) {
        install(HttpTimeout) {
            requestTimeoutMillis = 20_000
            connectTimeoutMillis = 5_000
        }
    }

    val valhallaUrl = System.getenv("VALHALLA_URL")
    val brouterUrl = System.getenv("BROUTER_URL")
    val geoEngines = mutableListOf<Pair<String, suspend (RouteRequestV1) -> Result<ValidatedRouteV1>>>()
    valhallaUrl?.takeIf { it.isNotBlank() }?.let { u ->
        val adapter = GeoValhallaAdapter(http, u)
        val call: suspend (RouteRequestV1) -> Result<ValidatedRouteV1> = { req -> adapter.plan(req) }
        geoEngines.add("valhalla" to call)
    }
    brouterUrl?.takeIf { it.isNotBlank() }?.let { u ->
        val adapter = GeoBRouterAdapter(http, u)
        val call: suspend (RouteRequestV1) -> Result<ValidatedRouteV1> = { req -> adapter.plan(req) }
        geoEngines.add("brouter" to call)
    }
    val routing = GeoRoutingService(geoEngines)

    // Cloud keys never live in source: stub provider until AI_PROVIDER wiring is configured out-of-band.
    val orchestrator = SchemaSafeOrchestrator(StubAiProvider())

    // A6/A7: Eine gemeinsame DataSource fuer Ledger + Consent, nur bei konfigurierter DB.
    // migrate() beim Start; Fehler -> Wallet 503 bzw. Consent-InMemory statt Crash.
    val sharedDs = if (dbConfig.isConfigured) {
        runCatching { dbConfig.openDataSource() }.getOrElse {
            environment.log.warn("DB not available: {}", it.message)
            null
        }
    } else {
        null
    }
    val ledgerRepository: PostgresLedgerRepository? = sharedDs?.let { ds ->
        runCatching { PostgresLedgerRepository(ds).also { it.migrate() } }.getOrElse {
            environment.log.warn("Ledger migrate failed: {}", it.message)
            null
        }
    }
    val wallet = ledgerRepository?.let { LedgerWalletAdapter(it) }
    val consentStore: ConsentStore = sharedDs?.let { ds ->
        runCatching { PostgresConsentStore(PostgresConsentRepository(ds).also { it.migrate() }) }.getOrElse {
            environment.log.warn("Consent migrate failed, using in-memory: {}", it.message)
            InMemoryConsentStore()
        }
    } ?: InMemoryConsentStore()
    val routeArchive: PostgresRouteArchive? = sharedDs?.let { ds ->
        runCatching { PostgresRouteArchive(ds).also { it.migrate() } }.getOrElse {
            environment.log.warn("Route archive migrate failed: {}", it.message)
            null
        }
    }

    install(CallLogging) {
        level = Level.INFO
    }
    install(ContentNegotiation) {
        json(
            Json {
                prettyPrint = true
                ignoreUnknownKeys = true
            },
        )
    }
    installErrorHandling()

    routing {
        healthRoutes(dbHealth)
        routingRoutes(routing)
        aiRoutes(orchestrator)
        walletRoutes(wallet)
        consentRoutes(consentStore)
        routeArchiveRoutes(routeArchive)
    }
}

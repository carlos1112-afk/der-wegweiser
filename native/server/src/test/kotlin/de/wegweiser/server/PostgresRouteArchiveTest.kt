package de.wegweiser.server

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.geometry.Distance
import de.wegweiser.server.adapters.PostgresRouteArchive
import de.wegweiser.server.routing.GeoRouterPlanning
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue

/** A3.5b: Archiv speichert/liest georouter-ValidatedRouteV1 (hash-integer). */
class PostgresRouteArchiveTest {
    private suspend fun fixtureRoute(): ValidatedRouteV1 {
        val req = GeoRouterPlanning.buildDestinationRequest(
            "arch-" + System.currentTimeMillis(), 52.52, 13.40, 52.53, 13.41, 1_000L,
        )
        val geom = listOf(Coordinate(52.52, 13.40), Coordinate(52.53, 13.41))
        val cand = GeoRouterPlanning.valhallaCandidate(
            requestId = req.requestId, id = "arch-route", geometry = geom,
            distanceMeters = Distance.cumulative(geom).last(), durationSeconds = 120.0,
            maneuvers = emptyList(), engineVersion = "test", profile = "bicycle",
        )
        return GeoRouterPlanning.validate(req, cand)
    }

    @Test
    fun savesAndReadsHashedRoute() {
        val url = System.getenv("WEGWEISER_JDBC_URL")
        if (url.isNullOrBlank()) {
            println("SKIP postgres route archive: WEGWEISER_JDBC_URL unset")
            return
        }
        val ds = HikariDataSource(HikariConfig().apply {
            jdbcUrl = url
            username = System.getenv("POSTGRES_USER")
            password = System.getenv("POSTGRES_PASSWORD")
            maximumPoolSize = 2
        })
        try {
            val archive = PostgresRouteArchive(ds)
            archive.migrate()
            val route = runBlocking { fixtureRoute() }
            runBlocking { archive.saveValidated(route) }
            val recent = runBlocking { archive.listRecent(10) }
            assertTrue(recent.any { it.contentHash == route.contentHash }, "saved georouter route must be readable")
        } finally {
            ds.close()
        }
    }
}
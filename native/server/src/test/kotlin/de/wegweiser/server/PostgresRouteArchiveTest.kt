package de.wegweiser.server

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import de.wegweiser.core.geo.GeoPoint
import de.wegweiser.core.routing.GuidanceCapability
import de.wegweiser.core.routing.Maneuver
import de.wegweiser.core.routing.RouteCandidateV1
import de.wegweiser.core.routing.RouteKind
import de.wegweiser.core.routing.RouteMetricsFactory
import de.wegweiser.core.routing.ValidatedRouteV1
import de.wegweiser.server.adapters.PostgresRouteArchive
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** A8: Archiv speichert/liest validierte Routen; Luftlinie wird nie archiviert. */
class PostgresRouteArchiveTest {
    private val a = GeoPoint(52.52, 13.40)
    private val b = GeoPoint(52.53, 13.41)

    private fun route(hash: String, engineId: String, ts: Long): ValidatedRouteV1 {
        val candidate = RouteCandidateV1(
            id = "c-$hash", geometry = listOf(a, b), maneuvers = listOf(Maneuver(0, "go", a)),
            metrics = RouteMetricsFactory.fromGeometry(listOf(a, b), source = "t"),
            engineId = engineId, engineVersion = "1", profileId = "bicycle",
            guidanceCapability = GuidanceCapability.turn_by_turn, kind = RouteKind.free,
        )
        return ValidatedRouteV1(candidate, requestId = "r", contentHash = hash, validationVersion = "v", validatedAtEpochMs = ts)
    }

    @Test
    fun savesReadsAndRejectsAirLine() {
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
            val hash = "a8-" + System.currentTimeMillis()
            runBlocking { archive.saveValidated(route(hash, "valhalla", 100L)) }
            val recent = runBlocking { archive.listRecent(10) }
            assertTrue(recent.any { it.contentHash == hash }, "saved route must be readable")
            // Luftlinie ohne Engine-Provenienz -> abgelehnt, nicht archiviert.
            val airHash = "air-" + System.currentTimeMillis()
            assertFailsWith<IllegalArgumentException> {
                runBlocking { archive.saveValidated(route(airHash, "", 200L)) }
            }
            val after = runBlocking { archive.listRecent(50) }
            assertTrue(after.none { it.contentHash == airHash }, "air-line must never be archived")
        } finally {
            ds.close()
        }
    }
}
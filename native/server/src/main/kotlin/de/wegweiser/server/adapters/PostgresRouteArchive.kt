package de.wegweiser.server.adapters

import de.wegweiser.core.data.RouteArchivePort
import de.wegweiser.core.routing.ValidatedRouteV1
import de.wegweiser.core.validation.RouteValidation
import de.wegweiser.core.validation.ValidationOutcome
import javax.sql.DataSource
import kotlinx.serialization.json.Json

/**
 * A8: Persistenz validierter Routen. Speichert NUR, was RouteValidation erneut akzeptiert —
 * eine Luftlinie/Track-only-Attrappe wird nie archiviert. JSON als content_hash-Schluessel.
 */
class PostgresRouteArchive(
    private val dataSource: DataSource,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : RouteArchivePort {
    fun migrate() {
        dataSource.connection.use { conn ->
            conn.createStatement().use { st ->
                st.executeUpdate(
                    "CREATE TABLE IF NOT EXISTS route_archive (" +
                        "content_hash text PRIMARY KEY, request_id text NOT NULL, route_json text NOT NULL, " +
                        "created_at_epoch_ms bigint NOT NULL)",
                )
            }
        }
    }

    override suspend fun saveValidated(route: ValidatedRouteV1) {
        // Fail-closed: erneut validieren, sonst keine Archivierung (Luftlinie/ohne Provenienz).
        val outcome = RouteValidation.validate(
            candidate = route.candidate,
            requestId = route.requestId,
            contentHash = route.contentHash,
            nowEpochMs = route.validatedAtEpochMs,
            requireTurnByTurn = false,
        )
        require(outcome is ValidationOutcome.Ok) { "route not valid for archive" }
        val encoded = json.encodeToString(ValidatedRouteV1.serializer(), route)
        dataSource.connection.use { conn ->
            conn.prepareStatement(
                "INSERT INTO route_archive (content_hash, request_id, route_json, created_at_epoch_ms) " +
                    "VALUES (?, ?, ?, ?) ON CONFLICT (content_hash) DO NOTHING",
            ).use { ps ->
                ps.setString(1, route.contentHash)
                ps.setString(2, route.requestId)
                ps.setString(3, encoded)
                ps.setLong(4, route.validatedAtEpochMs)
                ps.executeUpdate()
            }
        }
    }

    override suspend fun listRecent(limit: Int): List<ValidatedRouteV1> =
        dataSource.connection.use { conn ->
            conn.prepareStatement(
                "SELECT route_json FROM route_archive ORDER BY created_at_epoch_ms DESC LIMIT ?",
            ).use { ps ->
                ps.setInt(1, limit)
                ps.executeQuery().use { rs ->
                    val out = mutableListOf<ValidatedRouteV1>()
                    while (rs.next()) {
                        runCatching { json.decodeFromString(ValidatedRouteV1.serializer(), rs.getString(1)) }
                            .getOrNull()?.let { out.add(it) }
                    }
                    out
                }
            }
        }
}

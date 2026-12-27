package de.wegweiser.server.adapters

import der.wegweiser.georouter.contracts.RoutingJson
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.validation.RouteValidator
import javax.sql.DataSource

/**
 * A3.5b: Persistenz validierter Routen auf georouter-Typen (eine Wahrheit).
 * Speichert NUR integritätsgeprüfte [ValidatedRouteV1]; contentHash als Schlüssel.
 * Serialisierung über RoutingJson/ValidatedRouteSerializer (prüft Hash-Formate beim Laden).
 */
class PostgresRouteArchive(
    private val dataSource: DataSource,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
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

    suspend fun saveValidated(route: ValidatedRouteV1) {
        // Fail-closed: nur hash-integer Routen archivieren.
        require(RouteValidator.verifyIntegrity(route)) { "route not valid for archive" }
        val encoded = RoutingJson.encodeToString(ValidatedRouteV1.serializer(), route)
        dataSource.connection.use { conn ->
            conn.prepareStatement(
                "INSERT INTO route_archive (content_hash, request_id, route_json, created_at_epoch_ms) " +
                    "VALUES (?, ?, ?, ?) ON CONFLICT (content_hash) DO NOTHING",
            ).use { ps ->
                ps.setString(1, route.contentHash)
                ps.setString(2, route.requestId)
                ps.setString(3, encoded)
                ps.setLong(4, nowMs())
                ps.executeUpdate()
            }
        }
    }

    suspend fun listRecent(limit: Int): List<ValidatedRouteV1> =
        dataSource.connection.use { conn ->
            conn.prepareStatement(
                "SELECT route_json FROM route_archive ORDER BY created_at_epoch_ms DESC LIMIT ?",
            ).use { ps ->
                ps.setInt(1, limit)
                ps.executeQuery().use { rs ->
                    val out = mutableListOf<ValidatedRouteV1>()
                    while (rs.next()) {
                        runCatching {
                            RoutingJson.decodeFromString(ValidatedRouteV1.serializer(), rs.getString(1))
                        }.getOrNull()?.let { out.add(it) }
                    }
                    out
                }
            }
        }
}
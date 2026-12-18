package de.wegweiser.server.db

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import java.sql.Connection

/**
 * Postgres/PostGIS connection from environment — no secrets in source.
 * JDBC URL example: jdbc:postgresql://localhost:5432/wegweiser
 */
data class DatabaseConfig(
    val jdbcUrl: String?,
    val user: String?,
    val password: String?,
) {
    val isConfigured: Boolean
        get() = !jdbcUrl.isNullOrBlank()

    /** A6: DataSource fuer Ledger/Archiv. Caller schliesst sie. */
    fun openDataSource(): HikariDataSource = HikariDataSource(
        HikariConfig().apply {
            jdbcUrl = this@DatabaseConfig.jdbcUrl
            username = this@DatabaseConfig.user
            password = this@DatabaseConfig.password
            maximumPoolSize = 3
        },
    )

    companion object {
        fun fromEnv(): DatabaseConfig = DatabaseConfig(
            jdbcUrl = System.getenv("DATABASE_URL") ?: System.getenv("WEGWEISER_JDBC_URL"),
            user = System.getenv("DATABASE_USER") ?: System.getenv("POSTGRES_USER"),
            password = System.getenv("DATABASE_PASSWORD") ?: System.getenv("POSTGRES_PASSWORD"),
        )
    }
}

class DatabaseHealth(private val config: DatabaseConfig) {
    @Volatile
    private var dataSource: HikariDataSource? = null

    fun check(): DbCheckResult {
        if (!config.isConfigured) {
            return DbCheckResult(
                status = "not_configured",
                detail = "Set DATABASE_URL (and user/password) to enable Postgres. Server runs without DB for shell mode.",
                postgis = null,
            )
        }
        return try {
            val ds = dataSource ?: open().also { dataSource = it }
            ds.connection.use { conn ->
                val version = queryScalar(conn, "SELECT version()")
                val postgis = runCatching {
                    queryScalar(conn, "SELECT PostGIS_Version()")
                }.getOrNull()
                DbCheckResult(
                    status = "up",
                    detail = version?.take(120),
                    postgis = postgis,
                )
            }
        } catch (e: Exception) {
            DbCheckResult(
                status = "down",
                detail = e.message,
                postgis = null,
            )
        }
    }

    private fun open(): HikariDataSource {
        val hikari = HikariConfig().apply {
            jdbcUrl = config.jdbcUrl
            username = config.user
            password = config.password
            maximumPoolSize = 3
            connectionTimeout = 3_000
            validationTimeout = 2_000
            // fail fast for health
            initializationFailTimeout = -1
        }
        return HikariDataSource(hikari)
    }

    private fun queryScalar(conn: Connection, sql: String): String? {
        conn.createStatement().use { st ->
            st.executeQuery(sql).use { rs ->
                return if (rs.next()) rs.getString(1) else null
            }
        }
    }

    fun close() {
        dataSource?.close()
        dataSource = null
    }
}

data class DbCheckResult(
    val status: String,
    val detail: String?,
    val postgis: String?,
)

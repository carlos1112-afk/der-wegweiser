package de.wegweiser.server.adapters

import de.wegweiser.core.data.ConsentFeature
import de.wegweiser.core.data.ConsentPort
import java.util.concurrent.ConcurrentHashMap
import javax.sql.DataSource

/**
 * A7: Opt-in-Speicher pro Nutzer und Feature. Fail-closed: ohne Eintrag = kein Opt-in.
 * Echte Nutzerbindung kommt mit D2; die Route reicht die Identität durch.
 */
interface ConsentStore {
    fun get(userId: String, feature: ConsentFeature): Boolean
    fun set(userId: String, feature: ConsentFeature, granted: Boolean)
}

class InMemoryConsentStore : ConsentStore {
    private val grants = ConcurrentHashMap<String, Boolean>()
    private fun key(userId: String, feature: ConsentFeature) = "$userId|${feature.name}"
    override fun get(userId: String, feature: ConsentFeature): Boolean = grants[key(userId, feature)] == true
    override fun set(userId: String, feature: ConsentFeature, granted: Boolean) {
        grants[key(userId, feature)] = granted
    }
}

/** Postgres-Opt-in. Tabelle consent_optins(user_id, feature, granted). */
class PostgresConsentRepository(private val dataSource: DataSource) {
    fun migrate() {
        dataSource.connection.use { conn ->
            conn.createStatement().use { st ->
                st.executeUpdate(
                    "CREATE TABLE IF NOT EXISTS consent_optins (" +
                        "user_id text NOT NULL, feature text NOT NULL, granted boolean NOT NULL, " +
                        "PRIMARY KEY (user_id, feature))",
                )
            }
        }
    }

    fun has(userId: String, feature: ConsentFeature): Boolean =
        dataSource.connection.use { conn ->
            conn.prepareStatement("SELECT granted FROM consent_optins WHERE user_id = ? AND feature = ?").use { ps ->
                ps.setString(1, userId)
                ps.setString(2, feature.name)
                ps.executeQuery().use { rs -> if (rs.next()) rs.getBoolean(1) else false }
            }
        }

    fun set(userId: String, feature: ConsentFeature, granted: Boolean) {
        dataSource.connection.use { conn ->
            conn.prepareStatement(
                "INSERT INTO consent_optins (user_id, feature, granted) VALUES (?, ?, ?) " +
                    "ON CONFLICT (user_id, feature) DO UPDATE SET granted = EXCLUDED.granted",
            ).use { ps ->
                ps.setString(1, userId)
                ps.setString(2, feature.name)
                ps.setBoolean(3, granted)
                ps.executeUpdate()
            }
        }
    }
}

class PostgresConsentStore(private val repo: PostgresConsentRepository) : ConsentStore {
    override fun get(userId: String, feature: ConsentFeature): Boolean = repo.has(userId, feature)
    override fun set(userId: String, feature: ConsentFeature, granted: Boolean) = repo.set(userId, feature, granted)
}

/** ConsentPort für einen festen Nutzer (Route reicht die Identität durch). */
class UserConsentAdapter(private val userId: String, private val store: ConsentStore) : ConsentPort {
    override suspend fun hasOptIn(feature: ConsentFeature): Boolean = store.get(userId, feature)
    override suspend fun setOptIn(feature: ConsentFeature, granted: Boolean) = store.set(userId, feature, granted)
}

/** A7: Fail-closed Gate — eine Aktion (z.B. Gamification-Sync) läuft nur mit Opt-in. */
object ConsentGate {
    suspend fun <T> runIfOptedIn(consent: ConsentPort, feature: ConsentFeature, action: suspend () -> T): T? =
        if (consent.hasOptIn(feature)) action() else null
}
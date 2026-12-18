package de.wegweiser.server.adapters

import de.wegweiser.core.data.AuthPort

/**
 * A12: Klar markierte Dev-Identitaet als Seam, BIS ein echter Auth-Provider (D2) verdrahtet ist.
 * NICHT als Produktiv-Auth verwenden: liefert eine feste lokale Identitaet, keine echte Authentifizierung.
 */
class DevAuthPort(private val userId: String = DEV_USER_ID) : AuthPort {
    override suspend fun currentUserId(): String = userId
    override suspend fun signOut() = Unit
    companion object { const val DEV_USER_ID = "dev-local-user" }
}

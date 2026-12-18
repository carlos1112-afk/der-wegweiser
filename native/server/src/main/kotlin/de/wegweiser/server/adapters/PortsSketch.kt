package de.wegweiser.server.adapters

import de.wegweiser.core.data.AuthPort
import de.wegweiser.core.data.RouteArchivePort
import de.wegweiser.core.data.RoutingEnginePort
import de.wegweiser.core.data.RoutingEngineResult
import de.wegweiser.core.data.WalletPort
import de.wegweiser.core.routing.RoutePlanRequestV1
import de.wegweiser.core.routing.ValidatedRouteV1
import de.wegweiser.core.wallet.WalletBalance

/**
 * Portable adapter sketch — Firebase or Postgres implementations plug in here later.
 * W1 only defines the seams; no production writes.
 */
class NotConfiguredAuthPort : AuthPort {
    override suspend fun currentUserId(): String? = null
    override suspend fun signOut() = Unit
}

class NotConfiguredRoutingEngine : RoutingEnginePort {
    override suspend fun plan(request: RoutePlanRequestV1): RoutingEngineResult =
        RoutingEngineResult.Failure(
            code = "routing_not_configured",
            message = "No Valhalla/BRouter adapter wired yet (Welle 2)",
        )
}

class NotConfiguredRouteArchive : RouteArchivePort {
    override suspend fun saveValidated(route: ValidatedRouteV1) {
        error("archive not configured")
    }

    override suspend fun listRecent(limit: Int): List<ValidatedRouteV1> = emptyList()
}

class NotConfiguredWalletPort : WalletPort {
    override suspend fun balance(userId: String): WalletBalance = WalletBalance(0, 0)
}

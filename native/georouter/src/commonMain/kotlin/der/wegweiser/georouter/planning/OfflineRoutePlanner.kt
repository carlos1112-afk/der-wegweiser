package der.wegweiser.georouter.planning

import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.RoutingCapabilitiesV1
import der.wegweiser.georouter.contracts.ValidatedRouteV1

/**
 * Lokaler Planer (Android: BRouter-Kernel mit .rd5-Paketen; iOS: nicht verfügbar).
 * Beide Plattformen melden in Phase 1 ausdrücklich OFFLINE_UNAVAILABLE — keine Ersatzroute.
 */
expect class OfflineRoutePlanner() : RoutePlanner {
    override val capabilities: RoutingCapabilitiesV1
    override suspend fun isAvailable(): Boolean
    override suspend fun plan(request: RouteRequestV1): Result<ValidatedRouteV1>
    override suspend fun cancel()
}

/** Plattformuhr für Deadlines; ersetzbar in Tests. */
object SystemTime {
    var nowMsProvider: () -> Long = { currentTimeMs() }
    fun nowMs(): Long = nowMsProvider()
}

expect fun currentTimeMs(): Long

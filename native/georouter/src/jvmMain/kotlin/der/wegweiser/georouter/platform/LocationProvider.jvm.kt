package der.wegweiser.georouter.platform

import der.wegweiser.georouter.contracts.RouteLocation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** JVM/Server: kein Geräte-GPS. Kein Fix, kein erfundener Standort (leerer Flow). */
actual class LocationProvider actual constructor() {
    actual val hasPermission: Boolean = false
    actual suspend fun requestPermission(): Boolean = false
    actual fun locations(intervalMs: Long): Flow<RouteLocation> = emptyFlow()
}

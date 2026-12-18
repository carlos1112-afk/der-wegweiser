package der.wegweiser.georouter.platform

import der.wegweiser.georouter.contracts.RouteLocation
import kotlinx.coroutines.flow.Flow

/** Standortquelle: liefert GPS-Fixes als kalter Flow; Permissions werden vorab geprüft. */
expect class LocationProvider() {
    val hasPermission: Boolean
    suspend fun requestPermission(): Boolean
    fun locations(intervalMs: Long): Flow<RouteLocation>
}

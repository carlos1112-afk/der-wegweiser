package der.wegweiser.georouter.archive

import der.wegweiser.georouter.contracts.NavigationSessionV1
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import kotlinx.serialization.Serializable

enum class ArchiveType { PLANNED_ROUTE, UNDRIVEN_ROUTE, RIDE }

data class ArchiveEntry(
    val id: String,
    val type: ArchiveType,
    val savedAtMs: Long,
    val legacyUnverified: Boolean
)

/** Lokales Gerätearchiv. Speicherung vor Vorschau; neue Varianten überschreiben keine alten. */
interface RouteArchive {
    suspend fun saveRoute(route: ValidatedRouteV1, type: ArchiveType): ArchiveEntry
    suspend fun saveRide(session: NavigationSessionV1, track: List<GpsTrackPoint>): ArchiveEntry
    suspend fun loadRoute(id: String): ArchivedRoute?
    suspend fun loadRide(id: String): ArchivedRide?
    suspend fun list(type: ArchiveType): List<ArchiveEntry>
    suspend fun delete(id: String): Boolean
}

data class ArchivedRoute(val entry: ArchiveEntry, val route: ValidatedRouteV1)

data class ArchivedRide(val entry: ArchiveEntry, val session: NavigationSessionV1, val track: List<GpsTrackPoint>)

@Serializable
data class GpsTrackPoint(val lat: Double, val lng: Double, val timestampMs: Long, val accuracyM: Double?)

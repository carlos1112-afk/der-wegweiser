package de.wegweiser.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import der.wegweiser.georouter.archive.ArchivedRide
import der.wegweiser.georouter.archive.FileRouteArchive
import der.wegweiser.georouter.archive.GpsTrackPoint
import der.wegweiser.georouter.archive.RouteArchive
import der.wegweiser.georouter.archive.TrackSummary
import der.wegweiser.georouter.archive.initRouteArchive
import der.wegweiser.georouter.archive.platformArchiveStore
import der.wegweiser.georouter.archive.summarize
import der.wegweiser.georouter.contracts.NavigationSessionV1
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Gespeicherte Fahrt in der Übersicht. */
internal data class SavedRide(val id: String, val label: String?, val summary: TrackSummary) {
    /** Das Ziel ist das geplante; ob es erreicht wurde, steht damit nicht fest. */
    val title: String get() = label?.let { "Richtung $it" } ?: "Fahrt"
}

/** Lebt so lange wie der Prozess: Das Speichern läuft weiter, auch wenn die Fahrtanzeige schon geschlossen ist. */
internal val rideLog = RideLog(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))

/** Beendete Fahrten, nur auf diesem Gerät. Gelesen wird einmal je Prozess, danach hält sich die Liste selbst aktuell. */
internal class RideLog(private val scope: CoroutineScope, private val io: CoroutineDispatcher = Dispatchers.IO) {
    private val lock = Mutex()
    private var archive: RouteArchive? = null

    /** Neueste zuerst; null, solange geladen wird. */
    var rides: List<SavedRide>? by mutableStateOf(null)
        private set

    /** Die letzte Fahrt ließ sich nicht speichern, etwa weil der Speicher voll ist. */
    var failed by mutableStateOf(false)
        private set

    /** Laufendes oder letztes Speichern; der Fahrtdienst wartet darauf, damit Android den Prozess nicht vorher beendet. */
    var saving: Job? = null
        private set

    fun open(context: Context) {
        if (archive != null) return
        initRouteArchive(context)
        open(FileRouteArchive(platformArchiveStore()) { System.currentTimeMillis() })
    }

    fun open(from: RouteArchive) {
        archive = from
        scope.launch {
            lock.withLock {
                rides = withContext(io) { from.listRides() }.mapNotNull { ride -> ride.summary?.let { SavedRide(ride.entry.id, ride.label, it) } }
            }
        }
    }

    /** Speichert nur wirklich Gefahrenes; ein sofort wieder beendeter Start hinterlässt nichts. */
    fun save(session: NavigationSessionV1, track: List<GpsTrackPoint>, label: String?) {
        val to = archive ?: return
        failed = false
        saving = scope.launch {
            lock.withLock {
                try {
                    val saved = withContext(io) {
                        summarize(track)?.takeIf { it.distanceM >= MIN_RIDE_M }?.let { SavedRide(to.saveRide(session, track, label).id, label, it) }
                    }
                    if (saved != null) rides = listOf(saved) + rides.orEmpty()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failed = true
                }
            }
        }
    }

    suspend fun load(id: String): ArchivedRide? = withContext(io) { archive?.loadRide(id) }

    fun delete(id: String) {
        val from = archive ?: return
        scope.launch {
            lock.withLock { if (withContext(io) { from.delete(id) }) rides = rides?.filterNot { it.id == id } }
        }
    }

    companion object {
        const val MIN_RIDE_M = 50.0
    }
}

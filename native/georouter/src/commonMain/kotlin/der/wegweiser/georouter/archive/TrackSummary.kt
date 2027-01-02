package der.wegweiser.georouter.archive

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.geometry.Distance
import kotlin.math.max

/** Was von einer Fahrt wirklich gemessen ist. Die Dauer läuft vom ersten bis zum letzten Standort, Pausen zählen mit. */
data class TrackSummary(val startedAtMs: Long, val endedAtMs: Long, val distanceM: Double) {
    val durationMs: Long get() = endedAtMs - startedAtMs
}

/** null ohne einen einzigen brauchbaren Standort. */
fun summarize(track: List<GpsTrackPoint>): TrackSummary? {
    val path = trackPath(track)
    if (path.isEmpty()) return null
    val usable = track.filter(::isUsable)
    return TrackSummary(usable.minOf { it.timestampMs }, usable.maxOf { it.timestampMs }, Distance.totalM(path))
}

/**
 * Gefahrene Linie ohne GPS-Rauschen: Ein Standort zählt erst, wenn er weiter weg liegt, als er ungenau ist.
 * Sonst sammelte ein Halt an der Ampel Meter, die niemand gefahren ist. Unmögliche Sprünge fallen weg.
 */
fun trackPath(track: List<GpsTrackPoint>): List<Coordinate> {
    val path = ArrayList<Coordinate>()
    // Auch ein Standort ohne Bewegung zählt für das Tempo: Sonst dürfte ein Ausreißer nach einem langen Halt beliebig weit springen.
    var seen: GpsTrackPoint? = null
    for (point in track) {
        if (!isUsable(point)) continue
        val here = Coordinate(point.lat, point.lng)
        val before = seen
        if (before != null) {
            val elapsedS = (point.timestampMs - before.timestampMs) / 1000.0
            if (elapsedS <= 0.0 || Distance.betweenM(Coordinate(before.lat, before.lng), here) / elapsedS > MAX_SPEED_MPS) continue
        }
        seen = point
        if (path.isEmpty() || Distance.betweenM(path.last(), here) >= max(MIN_MOVE_M, point.accuracyM ?: 0.0)) path += here
    }
    return path
}

private fun isUsable(point: GpsTrackPoint): Boolean = point.accuracyM.let { it != null && it in 0.0..MAX_ACCURACY_M }

private const val MIN_MOVE_M = 10.0
private const val MAX_ACCURACY_M = 30.0
private const val MAX_SPEED_MPS = 30.0

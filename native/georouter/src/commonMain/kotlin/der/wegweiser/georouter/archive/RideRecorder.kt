package der.wegweiser.georouter.archive

import der.wegweiser.georouter.contracts.RouteLocation

/** Zeichnet den GPS-Track einer Fahrt auf; Speicherung erfolgt beim Abschluss über [RouteArchive]. */
class RideRecorder {
    private val points = mutableListOf<GpsTrackPoint>()
    private var recording = false

    val isRecording: Boolean get() = recording
    val track: List<GpsTrackPoint> get() = points.toList()

    fun start() {
        require(!recording) { "recording already running" }
        points.clear()
        recording = true
    }

    fun add(position: RouteLocation, nowMs: Long) {
        require(recording) { "recording not started" }
        require(nowMs >= position.observedAt) { "position timestamp in the future" }
        points.add(GpsTrackPoint(position.lat, position.lng, position.observedAt, position.accuracyM))
    }

    fun stop(): List<GpsTrackPoint> {
        recording = false
        return points.toList()
    }
}

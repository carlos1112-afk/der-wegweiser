package de.wegweiser.app.planning

import der.wegweiser.georouter.contracts.Coordinate

/** FOLLOW: Standort mittig. OVERVIEW: ganze Route. FREE: vom Nutzer verschoben, Karte bleibt stehen. */
internal enum class MapMode { FOLLOW, OVERVIEW, FREE }

internal enum class CameraAction { NONE, FIT_ROUTE, START_FOLLOW, MOVE_ALONG }

/** Entscheidet je Aktualisierung, ob und wie sich die Kamera bewegt (ohne Android, JVM-testbar). */
internal class MapCameraController {
    private var mode: MapMode? = null
    private var points: List<Coordinate>? = null
    private var position: Coordinate? = null
    var centered = false
        private set

    fun next(mode: MapMode, points: List<Coordinate>, position: Coordinate?): CameraAction {
        val modeChanged = this.mode != mode
        val geometryChanged = this.points != points
        val moved = this.position != position
        this.mode = mode
        this.points = points
        this.position = position
        if (mode != MapMode.FOLLOW) centered = false
        return when {
            mode == MapMode.FOLLOW && position != null -> when {
                !centered -> CameraAction.START_FOLLOW.also { centered = true }
                moved -> CameraAction.MOVE_ALONG
                else -> CameraAction.NONE
            }
            // Ohne Fix gibt es nichts zu verfolgen: Route zeigen, aber eine zentrierte Karte stehen lassen.
            mode == MapMode.FOLLOW -> if (geometryChanged && !centered) CameraAction.FIT_ROUTE else CameraAction.NONE
            mode == MapMode.OVERVIEW -> if (modeChanged || geometryChanged) CameraAction.FIT_ROUTE else CameraAction.NONE
            else -> if (geometryChanged) CameraAction.FIT_ROUTE else CameraAction.NONE
        }
    }
}

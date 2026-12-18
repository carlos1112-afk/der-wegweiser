package de.wegweiser.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.wegweiser.core.device.LocationFix
import de.wegweiser.core.routing.RideSessionController
import de.wegweiser.core.routing.ValidatedRouteV1
import de.wegweiser.core.ui.RideHudState

/**
 * B1/B2: Prozessweiter Ride-Zustand, den FGS (Fixes) und Shell (HUD) teilen.
 * Compose-observierbar; die Logik steckt im pure RideSessionController.
 */
object RideState {
    val controller = RideSessionController()

    var hud: RideHudState by mutableStateOf(RideHudState.idle)
        private set
    var remainingLabel: String by mutableStateOf("—")
        private set
    var offRoute: Boolean by mutableStateOf(false)
        private set
    var zoom: Int by mutableStateOf(RideSessionController.DEFAULT_ZOOM)
        private set

    fun start(route: ValidatedRouteV1? = null) {
        controller.start(route)
        refresh()
    }

    fun stop() {
        controller.stop()
        refresh()
    }

    fun onFix(fix: LocationFix) {
        controller.onFix(fix)
        refresh()
    }

    fun zoomIn() {
        controller.zoomIn()
        refresh()
    }

    fun zoomOut() {
        controller.zoomOut()
        refresh()
    }

    private fun refresh() {
        hud = controller.hudState()
        offRoute = controller.offRoute
        zoom = controller.zoomLevel
        val r = controller.remainingDistanceMeters()
        remainingLabel = r.value?.let { it.toInt().toString() + " m" } ?: "—"
    }
}
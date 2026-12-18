package de.wegweiser.core.routing

import de.wegweiser.core.device.LocationFix
import de.wegweiser.core.geo.MetricValue
import de.wegweiser.core.ui.HudProfiles
import de.wegweiser.core.ui.RideHudState

/**
 * B1/B2: Pure Ride-Zustand. Verarbeitet echte Location-Fixes ueber NavigationTracker und
 * leitet den HUD-Zustand ab — kein hartkodiertes hasFix, keine erfundene Restdistanz.
 * Die Android-Shell/FGS speist diesen Controller; die Logik ist ohne Hardware testbar.
 */
class RideSessionController {
    var rideStarted: Boolean = false
        private set
    var session: NavigationSessionV1? = null
        private set
    var lastFix: LocationFix? = null
        private set
    var offRoute: Boolean = false
        private set
    var zoomLevel: Int = DEFAULT_ZOOM
        private set

    val hasFix: Boolean get() = lastFix != null

    fun start(route: ValidatedRouteV1? = null) {
        rideStarted = true
        offRoute = false
        session = route?.let {
            NavigationSessionV1(
                sessionId = "ride-" + it.contentHash,
                originalRoute = it,
                remainingDistanceMeters = MetricValue.unknown("m", "navigation"),
            )
        }
    }

    fun stop() {
        rideStarted = false
        session = null
        offRoute = false
    }

    /** B2: Fix einspeisen. Mit aktiver Route -> NavigationTracker (Restdistanz/offRoute). */
    fun onFix(fix: LocationFix, nowEpochMs: Long = fix.timestampEpochMs) {
        lastFix = fix
        val s = session ?: return
        val update = NavigationTracker.update(s, fix.point, nowEpochMs)
        session = update.session
        offRoute = update.offRoute
    }

    fun zoomIn() {
        zoomLevel = (zoomLevel + 1).coerceAtMost(MAX_ZOOM)
    }

    fun zoomOut() {
        zoomLevel = (zoomLevel - 1).coerceAtLeast(MIN_ZOOM)
    }

    /** B1: HUD-Zustand aus echtem Fix + Ride-Status, nie hartkodiert. */
    fun hudState(): RideHudState = HudProfiles.rideState(hasFix = hasFix, rideStarted = rideStarted)

    fun remainingDistanceMeters(): MetricValue =
        session?.remainingDistanceMeters ?: MetricValue.unknown("m", "navigation")

    companion object {
        const val DEFAULT_ZOOM = 15
        const val MIN_ZOOM = 3
        const val MAX_ZOOM = 20
    }
}
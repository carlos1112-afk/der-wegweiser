package de.wegweiser.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.wegweiser.app.device.NavigationForegroundService
import de.wegweiser.core.device.LocationFix
import de.wegweiser.core.ui.HudProfiles
import de.wegweiser.core.ui.RideHudState
import der.wegweiser.georouter.archive.RideRecorder
import der.wegweiser.georouter.contracts.LocationSource
import der.wegweiser.georouter.contracts.NavigationSessionV1
import der.wegweiser.georouter.contracts.RouteLocation
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.navigation.NavigationSessionController
import der.wegweiser.georouter.navigation.NavigationStatus
import der.wegweiser.georouter.navigation.ProgressState

/**
 * WP-0.2: Prozessweiter Ride-Zustand auf georouter-Engine (NavigationSessionController +
 * RideRecorder), nicht mehr auf dem alten core.routing.RideSessionController.
 * FGS speist echte GPS-Fixes; Compose beobachtet diesen State (kein Singleton-Wechsel mehr).
 */
object RideState {
    var session: NavigationSessionController? = null
        private set

    private val recorder = RideRecorder()

    var lastFix: LocationFix? = null
        private set
    var progress: ProgressState? = null
        private set
    var isNavigating: Boolean by mutableStateOf(false)
        private set
    var hud: RideHudState by mutableStateOf(RideHudState.idle)
        private set
    var remainingLabel: String by mutableStateOf("—")
        private set
    var offRoute: Boolean by mutableStateOf(false)
        private set
    var zoom: Int by mutableStateOf(DEFAULT_ZOOM)
        private set

    /** Startet echte Navigation: Session + Recorder + Foreground-Service (nicht nur HUD). */
    fun startNavigation(context: Context, route: ValidatedRouteV1, request: RouteRequestV1) {
        startSession(route, request)
        NavigationForegroundService.start(context)
    }

    /** Session ohne Android-Kontext (JVM-testbar). */
    internal fun startSession(route: ValidatedRouteV1, request: RouteRequestV1) {
        session = NavigationSessionController(
            NavigationSessionV1(
                sessionId = "sess-" + route.id,
                originalRequest = request,
                originalRoute = route,
            ),
        ) { System.currentTimeMillis() }
        recorder.start()
        lastFix = null
        progress = null
        offRoute = false
        isNavigating = true
        remainingLabel = route.metrics.distanceM.value?.let { "${it.toInt()} m" } ?: "—"
        refreshHud()
    }

    /** Beendet Fahrt + FGS; Track bleibt für die spätere RideSummary erhalten. */
    fun stopNavigation(context: Context) {
        stopSession()
        NavigationForegroundService.stop(context)
    }

    /** Session beenden ohne Android-Kontext (JVM-testbar). */
    internal fun stopSession() {
        recorder.stop()
        session = null
        isNavigating = false
        offRoute = false
        progress = null
        refreshHud()
    }

    /** Echter GPS-Fix: in NavigationSessionController + RideRecorder einspeisen. */
    fun onFix(fix: LocationFix) {
        lastFix = fix
        val loc = toRouteLocation(fix)
        val s = session
        if (loc != null && s != null) {
            val p = s.update(loc)
            progress = p
            offRoute = p.status == NavigationStatus.OFF_ROUTE
            recorder.add(loc, maxOf(System.currentTimeMillis(), fix.timestampEpochMs))
            remainingLabel = remainingMeters(s).let { "${it.toInt()} m" }
        }
        refreshHud()
    }

    fun zoomIn() {
        zoom = (zoom + 1).coerceAtMost(MAX_ZOOM)
    }

    fun zoomOut() {
        zoom = (zoom - 1).coerceAtLeast(MIN_ZOOM)
    }

    /** Legacy-Debug-Start (Shell): kein Session-Ersatz, nur HUD/FGS-Bedienung. */
    fun start() {
        isNavigating = true
        refreshHud()
    }

    fun stop() {
        isNavigating = false
        refreshHud()
    }

    private fun remainingMeters(s: NavigationSessionController): Double =
        (s.tracker.totalDistanceM - s.tracker.progressM).coerceAtLeast(0.0)

    private fun refreshHud() {
        hud = HudProfiles.rideState(hasFix = lastFix != null, rideStarted = isNavigating)
    }

    private fun toRouteLocation(fix: LocationFix): RouteLocation? {
        val accuracyM = fix.accuracyMeters.value ?: return null
        return RouteLocation(
            lat = fix.point.lat,
            lng = fix.point.lon,
            source = LocationSource.GPS,
            observedAt = fix.timestampEpochMs,
            accuracyM = accuracyM,
            confirmed = true,
        )
    }

    private const val DEFAULT_ZOOM = 15
    private const val MIN_ZOOM = 3
    private const val MAX_ZOOM = 20
}
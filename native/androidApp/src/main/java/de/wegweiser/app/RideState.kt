package de.wegweiser.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.wegweiser.app.device.NavigationForegroundService
import de.wegweiser.app.ui.Format
import de.wegweiser.core.device.LocationFix
import de.wegweiser.core.ui.HudProfiles
import de.wegweiser.core.ui.RideHudState
import der.wegweiser.georouter.archive.RideRecorder
import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.LocationSource
import der.wegweiser.georouter.contracts.NavigationSessionV1
import der.wegweiser.georouter.contracts.RouteLocation
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.navigation.NavigationSessionController
import der.wegweiser.georouter.navigation.ProgressState

/** Berechnete, noch nicht übernommene Rückführung; an genau eine Session gebunden. */
class RejoinPlan(
    val session: NavigationSessionController,
    val connector: ValidatedRouteV1,
    val entryProgressM: Double,
    val geometry: List<Coordinate>,
)

/**
 * WP-0.2: Prozessweiter Ride-Zustand auf georouter-Engine (NavigationSessionController +
 * RideRecorder), nicht mehr auf dem alten core.routing.RideSessionController.
 * FGS speist echte GPS-Fixes; Compose beobachtet diesen State (kein Singleton-Wechsel mehr).
 */
object RideState {
    var session: NavigationSessionController? by mutableStateOf(null)
        private set

    private val recorder = RideRecorder()

    /** Austauschbar für Tests. */
    internal var log: RideLog = rideLog

    /** Name des Ziels für das Archiv; null, wenn es keinen hat. */
    private var goalName: String? = null

    var lastFix: LocationFix? by mutableStateOf(null)
        private set
    var progress: ProgressState? by mutableStateOf(null)
        private set

    /** Verschmolzene Geometrie (Verbinder + Rest), solange die Rückführung läuft; sonst null. */
    var rejoinGeometry: List<Coordinate>? by mutableStateOf(null)
        private set
    var isNavigating: Boolean by mutableStateOf(false)
        private set
    var hud: RideHudState by mutableStateOf(RideHudState.idle)
        private set
    var remainingLabel: String by mutableStateOf("—")
        private set
    var offRoute: Boolean by mutableStateOf(false)
        private set

    /** Die letzte Ansage ließ sich nicht sprechen, etwa ohne deutsche Stimme. */
    var voiceFailed: Boolean by mutableStateOf(false)
        internal set

    /** Abseits der Route und vor dem ersten Fix fehlt der Weg bis zur Route in der Reststrecke. */
    val remainingCaption: String
        get() = if (progress != null && !offRoute) "bis zum Ziel" else "Rest der Route"

    /** Ohne Signal ([stale]) ist die Strecke bis zum Ziel nur noch der letzte bekannte Stand. */
    fun remainingCaption(stale: Boolean): String = if (stale && !offRoute && progress != null) "zuletzt $remainingCaption" else remainingCaption

    /** Reststrecke als Satz, für Ansage und Benachrichtigung. */
    fun remainingSentence(stale: Boolean = false): String = when {
        progress == null || offRoute -> "Rest der Route: $remainingLabel"
        stale -> "Zuletzt noch $remainingLabel bis zum Ziel"
        else -> "Noch $remainingLabel bis zum Ziel"
    }

    /** Startet echte Navigation: Session + Recorder + Foreground-Service (nicht nur HUD). */
    fun startNavigation(context: Context, route: ValidatedRouteV1, request: RouteRequestV1, goalName: String? = null) {
        startSession(route, request, goalName)
        NavigationForegroundService.start(context)
    }

    /** Session ohne Android-Kontext (JVM-testbar). */
    internal fun startSession(route: ValidatedRouteV1, request: RouteRequestV1, goalName: String? = null) {
        // Eine noch laufende Fahrt zuerst beenden: RideRecorder.start() verweigert einen Doppelstart.
        stopSession()
        session = NavigationSessionController(
            NavigationSessionV1(
                sessionId = "sess-" + route.id,
                originalRequest = request,
                originalRoute = route,
            ),
        ) { System.currentTimeMillis() }
        this.goalName = goalName
        recorder.start()
        lastFix = null
        progress = null
        offRoute = false
        isNavigating = true
        voiceFailed = false
        remainingLabel = Format.distance(route.metrics.distanceM.value)
        refreshHud()
    }

    /** Beendet Fahrt + FGS. */
    fun stopNavigation(context: Context) {
        stopSession()
        NavigationForegroundService.stop(context)
    }

    /** Session beenden ohne Android-Kontext (JVM-testbar). Jeder Weg aus der Fahrt führt hier durch, also wird hier gespeichert. */
    internal fun stopSession() {
        val track = recorder.stop()
        session?.takeIf { AppConfig.keepRides }?.let { log.save(it.snapshot(), track, goalName) }
        goalName = null
        session = null
        isNavigating = false
        offRoute = false
        progress = null
        rejoinGeometry = null
        remainingLabel = "—"
        refreshHud()
    }

    /**
     * Übernimmt eine berechnete Rückführung in die laufende Navigation. false, wenn die Fahrt
     * inzwischen beendet/neu gestartet wurde oder der Fahrer nicht mehr off-route ist.
     */
    fun acceptRejoin(plan: RejoinPlan): Boolean {
        val s = session ?: return false
        if (s !== plan.session || !s.startRejoin(plan.connector, plan.entryProgressM)) return false
        rejoinGeometry = plan.geometry
        offRoute = false
        progress = null
        remainingLabel = Format.distance(s.remainingM)
        return true
    }

    /** Echter GPS-Fix: in NavigationSessionController + RideRecorder einspeisen. */
    fun onFix(fix: LocationFix) {
        lastFix = fix
        val loc = toRouteLocation(fix)
        val s = session
        if (loc != null && s != null) {
            val p = s.update(loc)
            progress = p
            if (s.connector == null) rejoinGeometry = null
            // Ein einzelner unsicherer Fix hebt einen bestätigten Off-Route-Zustand nicht auf.
            offRoute = s.connector == null && s.tracker.isOffRoute
            recorder.add(loc, maxOf(System.currentTimeMillis(), fix.timestampEpochMs))
            remainingLabel = Format.distance(s.remainingM)
        }
        refreshHud()
    }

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
}

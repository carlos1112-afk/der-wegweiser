package de.wegweiser.app.planning

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.wegweiser.app.ui.Tick
import der.wegweiser.georouter.contracts.ManeuverAction
import der.wegweiser.georouter.contracts.RoutingErrorCode
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.planning.RouteCoordinator
import der.wegweiser.georouter.platform.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Gewählte Orte einer Planung; null, solange noch keiner gewählt ist. */
internal data class PlanInput(val start: Place? = null, val goal: Place? = null) {
    fun place(end: RouteEnd): Place? = if (end == RouteEnd.GOAL) goal else start

    fun with(end: RouteEnd, place: Place): PlanInput = if (end == RouteEnd.GOAL) copy(goal = place) else copy(start = place)

    /** Was als Nächstes zu wählen ist; null, wenn beides da ist. */
    val missing: RouteEnd? get() = RouteEnd.entries.firstOrNull { place(it) == null }

    /** Für das Sichern über das Beenden der App im Hintergrund hinaus. */
    fun saved(): List<String> = listOf(start, goal).flatMap { p ->
        if (p == null) List(FIELDS) { "" } else listOf(p.name, p.detail, "${p.lat}", "${p.lon}", p.wayDistanceM?.toString().orEmpty())
    }

    companion object {
        private const val FIELDS = 5

        fun restore(saved: List<String>): PlanInput? = saved.takeIf { it.size == 2 * FIELDS }?.chunked(FIELDS)?.map { (name, detail, lat, lon, way) ->
            val at = (lat.coordinate(MAX_LAT) ?: return@map null) to (lon.coordinate(MAX_LON) ?: return@map null)
            Place(name, detail, at.first, at.second, way.toIntOrNull())
        }?.let { (start, goal) -> PlanInput(start, goal) }
    }
}

internal const val MAX_LAT = 90.0
internal const val MAX_LON = 180.0

internal fun String.coordinate(limit: Double): Double? =
    trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it in -limit..limit }

/** „52.5200, 13.4050“ aus einer Karten-App: Breite und Länge in einem Stück eingefügt; sonst null. */
internal fun coordinatePair(text: String): Pair<String, String>? =
    Regex("""\s*([-+]?\d{1,3}\.\d+)\s*[,;\s]\s*([-+]?\d{1,3}\.\d+)\s*""").matchEntire(text)?.destructured?.let { (lat, lon) -> lat to lon }

/** Hält Eingaben und Ergebnis, damit ein Wechsel des Bereichs keine geplante Route verwirft. */
internal object PlannerModel {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var baseUrl: String? = null

    var input by mutableStateOf(PlanInput())
    var plannedInput: PlanInput? by mutableStateOf(null)
        private set
    var coordinator: RouteCoordinator? by mutableStateOf(null)
        private set

    private var announced: RouteCoordinator.State? = null

    /** true nur beim ersten Mal je Ergebnis: Wer zurückkommt, bekommt es nicht noch einmal vorgeführt. */
    fun announce(state: RouteCoordinator.State): Boolean = (announced !== state).also { announced = state }

    /** Fertig geplante, noch nicht gefahrene Route zu den aktuellen Eingaben. */
    fun readyRoute(state: RouteCoordinator.State?): ValidatedRouteV1? = when (state) {
        is RouteCoordinator.State.Preview -> state.route
        is RouteCoordinator.State.Accepted -> state.route
        else -> null
    }.takeIf { plannedInput == input }

    /** Neuer Server oder beendete Fahrt: mit frischem Zustand beginnen. */
    fun prepare(http: HttpClient, url: String, riding: Boolean) {
        val finished = coordinator?.state?.value is RouteCoordinator.State.Navigating && !riding
        if (coordinator == null || baseUrl != url || finished) {
            baseUrl = url
            restart(http)
        }
    }

    fun restart(http: HttpClient) {
        coordinator = onlineCoordinator(http, baseUrl ?: return)
        plannedInput = null
    }

    fun choose(end: RouteEnd, place: Place) {
        input = input.with(end, place)
    }

    fun plan() {
        val active = coordinator ?: return
        val start = input.start ?: return
        val goal = input.goal ?: return
        val state = active.state.value
        if (state is RouteCoordinator.State.Planning || state is RouteCoordinator.State.Navigating) return
        plannedInput = input
        val now = System.currentTimeMillis()
        scope.launch { active.plan(GeoRequests.destination(start.lat, start.lon, goal.lat, goal.lon, now, "app-$now")) }
    }
}

/** Abbiegungen der Route als Striche an der Linie; Geradeaus, Kreisverkehr und Ziel haben keine Seite. */
internal fun routeTicks(route: ValidatedRouteV1): List<Tick> {
    val total = route.metrics.distanceM.value?.takeIf { it > 0.0 } ?: return emptyList()
    return route.maneuvers.mapNotNull { m ->
        val right = when (m.action) {
            ManeuverAction.TURN_RIGHT, ManeuverAction.SLIGHT_RIGHT -> true
            ManeuverAction.TURN_LEFT, ManeuverAction.SLIGHT_LEFT -> false
            else -> return@mapNotNull null
        }
        Tick((m.distanceAlongM / total).toFloat(), right)
    }
}

internal fun planningErrorText(code: RoutingErrorCode): String = when (code) {
    RoutingErrorCode.UNAVAILABLE -> "Server nicht erreichbar. Prüfe Verbindung und Server-Adresse."
    RoutingErrorCode.OUTSIDE_COVERAGE, RoutingErrorCode.MISSING_SEGMENTS -> "Dieses Gebiet wird noch nicht abgedeckt."
    RoutingErrorCode.NO_ROUTE, RoutingErrorCode.NO_MATCHING_ROUTE, RoutingErrorCode.NO_RESULTS -> "Zwischen diesen Punkten gibt es keine Radroute."
    RoutingErrorCode.ENDPOINT_MISMATCH -> "Start oder Ziel liegt zu weit vom nächsten Weg entfernt."
    RoutingErrorCode.INVALID_START, RoutingErrorCode.INVALID_REQUEST -> "Start oder Ziel ist ungültig."
    RoutingErrorCode.RATE_LIMITED -> "Zu viele Anfragen. Versuch es gleich noch einmal."
    else -> "Der Server hat keine Route geliefert."
}

package de.wegweiser.app.planning

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.wegweiser.app.ui.Tick
import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.LocationSource
import der.wegweiser.georouter.contracts.ManeuverAction
import der.wegweiser.georouter.contracts.RouteLocation
import der.wegweiser.georouter.contracts.RoutingErrorCode
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.planning.RouteCoordinator
import der.wegweiser.georouter.platform.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Gewählte Enden einer Planung; null, solange noch nichts gewählt ist. Meist geht es hier los, daher die Vorgabe beim Start. */
internal data class PlanInput(val start: Spot? = MyLocation, val goal: Spot? = null) {
    fun spot(end: RouteEnd): Spot? = if (end == RouteEnd.GOAL) goal else start

    fun with(end: RouteEnd, spot: Spot): PlanInput = if (end == RouteEnd.GOAL) copy(goal = spot) else copy(start = spot)

    fun swapped(): PlanInput = PlanInput(start = goal, goal = start)

    /** Welches Ende der eigene Standort ist; null, wenn keines. */
    val mine: RouteEnd? get() = RouteEnd.entries.firstOrNull { spot(it) == MyLocation }

    /** Was als Nächstes zu wählen ist; null, wenn beides da ist. */
    val missing: RouteEnd? get() = RouteEnd.entries.firstOrNull { spot(it) == null }

    /** Für das Sichern über das Beenden der App im Hintergrund hinaus. */
    fun saved(): List<String> = listOf(start, goal).flatMap { s ->
        when (s) {
            null -> List(FIELDS) { "" }
            // Ohne Koordinaten: Ein Ort kann genauso heißen, hat aber immer welche.
            MyLocation -> listOf(MyLocation.LABEL) + List(FIELDS - 1) { "" }
            is Place -> listOf(s.name, s.detail, "${s.lat}", "${s.lon}", s.wayDistanceM?.toString().orEmpty())
        }
    }

    companion object {
        private const val FIELDS = 5

        fun restore(saved: List<String>): PlanInput? = saved.takeIf { it.size == 2 * FIELDS }?.chunked(FIELDS)?.map { (name, detail, lat, lon, way) ->
            if (name == MyLocation.LABEL && lat.isEmpty()) return@map MyLocation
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

/** Überlebt Drehen und Seitenwechsel. */
internal object PlannerModel : Planner(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))

/** Hält Eingaben und Ergebnis, damit ein Wechsel des Bereichs keine geplante Route verwirft. */
internal open class Planner(
    private val scope: CoroutineScope,
    private val newCoordinator: (HttpClient, String) -> RouteCoordinator = ::onlineCoordinator,
) {
    private var baseUrl: String? = null
    private var job: Job? = null

    var input by mutableStateOf(PlanInput())

    /** Der Standort wird gerade gemessen; erst danach beginnt die eigentliche Planung. */
    var locating by mutableStateOf(false)
        private set

    /** Standort, mit dem [plannedInput] berechnet wurde; null, wenn keiner nötig war. */
    var position: Position? by mutableStateOf(null)
        private set
    var problem: LocationProblem? by mutableStateOf(null)
        private set

    /** Zählt jede Standort-Meldung, auch wenn dieselbe zweimal kommt. */
    var problems by mutableIntStateOf(0)
        private set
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
        val url = baseUrl ?: return
        job?.cancel()
        locating = false
        coordinator = newCoordinator(http, url)
        plannedInput = null
        position = null
        problem = null
    }

    fun choose(end: RouteEnd, spot: Spot) {
        input = input.with(end, spot)
        problem = null
    }

    fun swap() {
        input = input.swapped()
        problem = null
    }

    fun report(problem: LocationProblem) {
        this.problem = problem
        problems++
    }

    fun clearProblem() {
        problem = null
    }

    /** Misst bei Bedarf zuerst den Standort. Gelingt das nicht, bleibt eine schon berechnete Route bestehen. */
    fun plan(locate: suspend () -> Located) {
        val active = coordinator ?: return
        val wanted = input
        if (wanted.missing != null || locating || active.isBusy) return
        problem = null
        locating = wanted.mine != null
        job = scope.launch {
            val here = if (wanted.mine == null) null else {
                val found = locate()
                // Ein Neustart der Planung bricht ab; seine Antwort darf nichts mehr ändern.
                ensureActive()
                locating = false
                when (found) {
                    is Located.At -> found.position
                    is Located.Failed -> return@launch report(found.problem)
                }
            }
            // Während der Messung kann eine Fahrt begonnen haben; dann gilt deren Route.
            if (active.isBusy) return@launch
            val now = System.currentTimeMillis()
            val start = wanted.start.at(here) ?: return@launch
            val goal = wanted.goal.at(here) ?: return@launch
            plannedInput = wanted
            position = here
            active.plan(GeoRequests.destination(startLocation(start, here, now), Coordinate(goal.lat, goal.lon), now, "app-$now"))
        }
    }
}

private val RouteCoordinator.isBusy: Boolean
    get() = state.value.let { it is RouteCoordinator.State.Planning || it is RouteCoordinator.State.Navigating }

private fun Spot?.at(here: Position?): Place? = if (this == MyLocation) here?.place else this as? Place

/** Gemessen ist der Start nur, wenn er wirklich dort liegt, wo das GPS ihn sah, nicht auf dem nächsten Weg. */
private fun startLocation(start: Place, here: Position?, nowMs: Long): RouteLocation {
    val measured = here?.takeIf { it.place === start && start.wayDistanceM == null }
    return RouteLocation(
        lat = start.lat, lng = start.lon, source = if (measured == null) LocationSource.MANUAL else LocationSource.GPS,
        observedAt = measured?.atMs?.takeIf { it > 0 } ?: nowMs, accuracyM = measured?.accuracyM, confirmed = true,
    )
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

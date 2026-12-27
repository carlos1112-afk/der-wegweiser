package der.wegweiser.georouter.planning

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.PlanningMode
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.RoutingCapabilitiesV1
import der.wegweiser.georouter.contracts.RoutingError
import der.wegweiser.georouter.contracts.RoutingErrorCode
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.validation.isValidatedRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Planungsauftrag: Ziel, optionale Kriterien-Überschreibung, gewünschter Modus. */
data class PlanningInput(
    val destination: Coordinate,
    val planning: PlanningMode = PlanningMode.STANDARD
)

/**
 * Zustandsautomat der Routenplanung.
 * Erlaubte Übergänge:
 *   Idle | Preview | Accepted | Completed | Error → Planning
 *   Planning → Preview | Error
 *   Preview → Accepted | Idle
 *   Accepted → Navigating
 *   Navigating → Completed | Accepted
 * Jeder andere Übergang wirft IllegalStateException.
 * Ein Reset während laufender Planung entwertet das spätere Ergebnis (Generation-Guard).
 */
class RouteCoordinator(
    private val capabilities: RoutingCapabilitiesV1,
    private val freePlanner: RoutePlanner,
    private val premiumPlanner: RoutePlanner? = null,
    private val offlinePlanner: RoutePlanner? = null
) {
    sealed class State {
        data object Idle : State()
        data class Planning(val request: RouteRequestV1, val tier: PlanningTier) : State()
        data class Preview(val request: RouteRequestV1, val route: ValidatedRouteV1) : State()
        data class Accepted(val request: RouteRequestV1, val route: ValidatedRouteV1) : State()
        data class Navigating(val request: RouteRequestV1, val route: ValidatedRouteV1) : State()
        data class Completed(val request: RouteRequestV1, val route: ValidatedRouteV1) : State()
        data class Error(val request: RouteRequestV1?, val error: RoutingError) : State()
    }

    enum class PlanningTier { FREE, PREMIUM, OFFLINE, NONE }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()
    private var generation = 0L

    private inline fun <reified T : State> currentAs(): T? = _state.value as? T

    /** Startet die Planung mit einem fertigen Request. Nicht während Planning oder Navigating. */
    suspend fun plan(request: RouteRequestV1): Result<ValidatedRouteV1> {
        val current = _state.value
        check(current !is State.Planning && current !is State.Navigating) {
            "plan() not allowed from ${stateName(current)}"
        }
        val myGeneration = ++generation
        val tier = selectTier(request.planning)
        _state.value = State.Planning(request, tier)

        val planner = when (tier) {
            PlanningTier.FREE -> if (request.planning == PlanningMode.AI) null else freePlanner
            PlanningTier.PREMIUM -> premiumPlanner
            PlanningTier.OFFLINE -> offlinePlanner
            PlanningTier.NONE -> null
        }
        if (planner == null) {
            val error = RoutingError(
                when {
                    request.planning == PlanningMode.AI -> RoutingErrorCode.PREMIUM_UNAVAILABLE
                    tier == PlanningTier.OFFLINE -> RoutingErrorCode.OFFLINE_UNAVAILABLE
                    else -> RoutingErrorCode.UNAVAILABLE
                },
                "no planner available for tier $tier"
            )
            if (myGeneration == generation) _state.value = State.Error(request, error)
            return Result.failure(error)
        }
        val result = try {
            planner.plan(request)
        } catch (e: CancellationException) {
            if (myGeneration == generation) _state.value = State.Idle
            throw e
        } catch (e: RoutingError) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(RoutingError(RoutingErrorCode.UNAVAILABLE, e.message ?: "planner failed"))
        }
        if (myGeneration != generation) {
            return Result.failure(RoutingError(RoutingErrorCode.CANCELLED, "planning superseded"))
        }
        return if (result.isSuccess) {
            val route = result.getOrThrow()
            if (!isValidatedRoute(route)) {
                val error = RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "route is not registered as validated")
                _state.value = State.Error(request, error)
                Result.failure(error)
            } else {
                _state.value = State.Preview(request, route)
                Result.success(route)
            }
        } else {
            val error = result.exceptionOrNull() as? RoutingError
                ?: RoutingError(RoutingErrorCode.UNAVAILABLE, result.exceptionOrNull()?.message ?: "planner failed")
            _state.value = State.Error(request, error)
            Result.failure(error)
        }
    }

    /** Übernimmt die Vorschauroute. Nur aus Preview erlaubt. */
    fun accept(): ValidatedRouteV1 {
        val s = currentAs<State.Preview>() ?: illegal("accept", "Preview")
        _state.value = State.Accepted(s.request, s.route)
        return s.route
    }

    /** Verwirft die Vorschau. Nur aus Preview erlaubt. */
    fun discard() {
        currentAs<State.Preview>() ?: illegal("discard", "Preview")
        _state.value = State.Idle
    }

    /** Startet die Navigation. Nur aus Accepted erlaubt. */
    fun startNavigation() {
        val s = currentAs<State.Accepted>() ?: illegal("startNavigation", "Accepted")
        _state.value = State.Navigating(s.request, s.route)
    }

    /** Beendet die Navigation regulär. Nur aus Navigating erlaubt. */
    fun completeNavigation() {
        val s = currentAs<State.Navigating>() ?: illegal("completeNavigation", "Navigating")
        _state.value = State.Completed(s.request, s.route)
    }

    /** Bricht die laufende Navigation ab; Route bleibt als Accepted erhalten. */
    fun abortNavigation() {
        val s = currentAs<State.Navigating>() ?: illegal("abortNavigation", "Navigating")
        _state.value = State.Accepted(s.request, s.route)
    }

    /** Setzt den Koordinator auf Idle; bricht eine laufende Planung ab. */
    suspend fun reset() {
        val current = _state.value
        generation++
        if (current is State.Planning) {
            when (current.tier) {
                PlanningTier.FREE -> freePlanner.cancel()
                PlanningTier.PREMIUM -> premiumPlanner?.cancel()
                PlanningTier.OFFLINE -> offlinePlanner?.cancel()
                PlanningTier.NONE -> { }
            }
        }
        _state.value = State.Idle
    }

    /**
     * Standard plant online (FREE), solange das kostenlose Routing aktiv ist. Offline wird nur
     * gewählt, wenn FREE deaktiviert und ein Offline-Planer vorhanden ist. AI verlangt PREMIUM;
     * ohne Premium-Planer gibt es keinen stillen Fallback auf FREE (plan() meldet PREMIUM_UNAVAILABLE).
     */
    fun selectTier(requested: PlanningMode): PlanningTier = when {
        requested == PlanningMode.AI ->
            if (capabilities.premiumEnabled && premiumPlanner != null) PlanningTier.PREMIUM else PlanningTier.NONE
        capabilities.freeEnabled -> PlanningTier.FREE
        capabilities.offlineEnabled && offlinePlanner != null -> PlanningTier.OFFLINE
        else -> PlanningTier.NONE
    }

    private fun illegal(op: String, expected: String): Nothing =
        throw IllegalStateException("$op requires $expected, was ${stateName(_state.value)}")

    private fun stateName(state: State): String = when (state) {
        is State.Idle -> "Idle"
        is State.Planning -> "Planning"
        is State.Preview -> "Preview"
        is State.Accepted -> "Accepted"
        is State.Navigating -> "Navigating"
        is State.Completed -> "Completed"
        is State.Error -> "Error"
    }
}

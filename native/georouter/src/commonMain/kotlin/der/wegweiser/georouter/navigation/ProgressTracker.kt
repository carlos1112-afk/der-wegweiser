package der.wegweiser.georouter.navigation

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.LocationSource
import der.wegweiser.georouter.contracts.ManeuverAction
import der.wegweiser.georouter.contracts.ManeuverV1
import der.wegweiser.georouter.contracts.RejoinCandidate
import der.wegweiser.georouter.contracts.RouteLocation
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.geometry.Distance
import der.wegweiser.georouter.geometry.Projection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.max
import kotlin.math.min

enum class NavigationStatus { ON_ROUTE, OFF_ROUTE, POSITION_UNCERTAIN, ARRIVED }

data class ProgressState(
    val status: NavigationStatus,
    val progressM: Double,
    val distanceFromRouteM: Double?,
    val shouldRequestRejoin: Boolean,
    val nextManeuver: ManeuverV1?,
    /** Strecke bis [nextManeuver]; gilt auch auf dem Verbinder, wo progressM die Originalroute zählt. */
    val nextManeuverInM: Double? = null,
    /** Die nächsten beiden Manöver, bei denen etwas zu tun ist, also ohne „geradeaus“. Nur mit sicherer Position. */
    val turnsAhead: List<TurnAhead> = emptyList()
)

data class TurnAhead(val maneuver: ManeuverV1, val inM: Double)

/**
 * Reiner Pilot-Tracker: Segmentprojektion mit Fenster, Hysterese für Off-/On-Route,
 * Sprungerkennung, Ankunft und Rejoin-Trigger. Kein Netz, keine KI, keine Seiteneffekte
 * außer dem eigenen StateFlow. Zeit wird vom Aufrufer injiziert (Testbarkeit).
 */
class ProgressTracker(
    private val route: ValidatedRouteV1,
    restoredProgressM: Double = 0.0
) {
    private val lengths = Distance.cumulative(route.geometry)
    private val totalM = lengths.last()

    private var progress: Double
    private var previous: RouteLocation? = null
    private var offSince: Long? = null
    private var offCount = 0
    private var onSince: Long? = null
    private var onCount = 0
    private var offRoute = false
    private var rejoinActive = false
    private var lastRejoinAt: Long? = null

    private val _state: MutableStateFlow<ProgressState>
    val state: StateFlow<ProgressState>

    init {
        require(restoredProgressM.isFinite() && restoredProgressM >= 0.0 && restoredProgressM <= totalM) {
            "restored progress $restoredProgressM outside [0, $totalM]"
        }
        progress = restoredProgressM
        val initial = onRoute()
        _state = MutableStateFlow(initial)
        state = _state.asStateFlow()
    }

    val progressM: Double get() = progress

    val totalDistanceM: Double get() = totalM

    /** Bestätigter Off-Route-Zustand; bleibt auch bei einzelnen unsicheren Fixes erhalten. */
    val isOffRoute: Boolean get() = offRoute

    /**
     * Setzt den Fortschritt nach abgeschlossenem Rejoin auf den Eintrittspunkt. Nötig, weil das
     * Suchfenster von [update] einen weit vorausliegenden Eintrittspunkt sonst nie erreicht.
     */
    fun resumeAt(progressM: Double): ProgressState {
        require(progressM.isFinite() && progressM in 0.0..totalM) { "resume progress $progressM outside [0, $totalM]" }
        progress = max(progress, progressM)
        offRoute = false
        resetEvidence()
        finishRejoin()
        val ps = onRoute()
        _state.value = ps
        return ps
    }

    /** Rejoin abgeschlossen (Verbinder übernommen oder verworfen): Sperrzeit beginnt neu. */
    fun finishRejoin() {
        rejoinActive = false
    }

    fun update(position: RouteLocation, nowMs: Long): ProgressState {
        val qualityOk = position.source == LocationSource.GPS &&
            position.accuracyM != null &&
            position.accuracyM in 0.0..MAX_ACCURACY_M &&
            nowMs >= position.observedAt &&
            nowMs - position.observedAt <= MAX_FIX_AGE_MS &&
            (previous == null || position.observedAt > previous!!.observedAt)
        if (!qualityOk) return uncertain()

        val last = previous
        if (last != null) {
            val elapsedS = (position.observedAt - last.observedAt) / 1000.0
            val maxPlausibleM = elapsedS * MAX_SPEED_MPS + 2.0 * (position.accuracyM!! + (last.accuracyM ?: 0.0))
            val jumped = Distance.betweenM(
                Coordinate(position.lat, position.lng),
                Coordinate(last.lat, last.lng)
            ) > maxPlausibleM
            if (jumped) {
                previous = position
                return uncertain()
            }
        }
        previous = position

        val elapsedS = if (last != null) (position.observedAt - last.observedAt) / 1000.0 else 0.0
        val aheadM = if (last != null) min(500.0, elapsedS * MAX_SPEED_MPS + 2.0 * position.accuracyM!! + 50.0) else 100.0
        val threshold = max(OFF_ROUTE_MIN_M, 2.0 * position.accuracyM!!)
        val projection = Projection.projectRoute(
            position = Coordinate(position.lat, position.lng),
            geometry = route.geometry,
            minProgressM = max(0.0, progress - BEHIND_M),
            maxProgressM = progress + aheadM
        )
            // Kein Lot im Fenster: nur wer von der gesamten Route weit weg ist, zählt als off-route.
            // Nahe an einem anderen Abschnitt bleibt die Lage unklar.
            ?: Projection.projectRoute(Coordinate(position.lat, position.lng), route.geometry)
                ?.takeIf { it.distanceM > threshold }
            ?: return uncertain()

        if (projection.distanceM > threshold) {
            onSince = null; onCount = 0
            if (offSince == null) offSince = position.observedAt
            offCount++
            if (offCount >= OFF_MIN_COUNT && position.observedAt - offSince!! >= OFF_MIN_MS) offRoute = true
        } else {
            offSince = null; offCount = 0
            if (projection.distanceM < ON_ROUTE_M) {
                if (onSince == null) onSince = position.observedAt
                onCount++
                if (onCount >= ON_MIN_COUNT && position.observedAt - onSince!! >= ON_MIN_MS) offRoute = false
            } else {
                onSince = null; onCount = 0
            }
            if (!offRoute) progress = max(progress, projection.progressM)
        }

        val arrived = !offRoute &&
            totalM - progress <= ARRIVAL_M &&
            Distance.betweenM(Coordinate(position.lat, position.lng), route.geometry.last()) <= ARRIVAL_M

        val cooldownOver = lastRejoinAt == null || nowMs - lastRejoinAt!! >= REJOIN_COOLDOWN_MS
        val shouldRejoin = offRoute && !rejoinActive && cooldownOver
        if (shouldRejoin) {
            rejoinActive = true
            lastRejoinAt = nowMs
        }

        val next = if (!offRoute && !arrived) nextManeuver() else null
        val result = ProgressState(
            status = when {
                arrived -> NavigationStatus.ARRIVED
                offRoute -> NavigationStatus.OFF_ROUTE
                else -> NavigationStatus.ON_ROUTE
            },
            progressM = progress,
            distanceFromRouteM = projection.distanceM,
            shouldRequestRejoin = shouldRejoin,
            nextManeuver = next,
            nextManeuverInM = next?.let { it.distanceAlongM - progress },
            turnsAhead = if (next == null) emptyList() else turnsFrom(progress, 0.0)
        )
        _state.value = result
        return result
    }

    /**
     * Bis zu 5 Wiedereintrittskandidaten auf der Originalroute: maximal 5 km voraus,
     * niemals über den nächsten unerledigten Pflichtstopp hinaus.
     */
    fun rejoinCandidates(nextMandatoryStopM: Double?): List<RejoinCandidate> {
        val limit = minOf(progress + REJOIN_LOOKAHEAD_M, nextMandatoryStopM ?: totalM, totalM)
        if (!limit.isFinite() || limit <= progress) return emptyList()
        val result = ArrayList<RejoinCandidate>(5)
        for (n in 1..5) {
            val target = progress + (limit - progress) * n / 5.0
            val index = lengths.indexOfFirst { it >= target }
            if (index <= 0) continue
            val fromM = lengths[index - 1]
            val toM = lengths[index]
            if (toM <= fromM) continue
            val t = (target - fromM) / (toM - fromM)
            val a = route.geometry[index - 1]
            val b = route.geometry[index]
            result.add(
                RejoinCandidate(
                    progressM = target,
                    position = Coordinate(a.lat + t * (b.lat - a.lat), a.lng + t * (b.lng - a.lng))
                )
            )
        }
        return result
    }

    private fun onRoute(): ProgressState = nextManeuver().let {
        ProgressState(NavigationStatus.ON_ROUTE, progress, null, false, it, it?.let { m -> m.distanceAlongM - progress }, turnsFrom(progress, 0.0))
    }

    private fun nextManeuver(): ManeuverV1? = route.maneuvers.firstOrNull { it.distanceAlongM > progress }

    /** [beforeM]: Weg bis zum Punkt [fromM] dieser Route, etwa der Rest eines Verbinders. */
    internal fun turnsFrom(fromM: Double, beforeM: Double): List<TurnAhead> =
        route.maneuvers.asSequence()
            .filter { it.distanceAlongM > fromM && it.action != ManeuverAction.STRAIGHT }
            .take(2)
            .map { TurnAhead(it, beforeM + it.distanceAlongM - fromM) }
            .toList()

    private fun resetEvidence() {
        offSince = null; offCount = 0; onSince = null; onCount = 0
    }

    private fun uncertain(): ProgressState {
        resetEvidence()
        val ps = ProgressState(NavigationStatus.POSITION_UNCERTAIN, progress, null, false, null)
        _state.value = ps
        return ps
    }

    companion object {
        const val MAX_FIX_AGE_MS = 10_000L
        const val MAX_ACCURACY_M = 30.0
        const val MAX_SPEED_MPS = 15.0
        const val BEHIND_M = 30.0
        const val OFF_ROUTE_MIN_M = 35.0
        const val OFF_MIN_COUNT = 3
        const val OFF_MIN_MS = 8_000L
        const val ON_ROUTE_M = 20.0
        const val ON_MIN_COUNT = 2
        const val ON_MIN_MS = 5_000L
        const val ARRIVAL_M = 20.0
        const val REJOIN_COOLDOWN_MS = 20_000L
        const val REJOIN_LOOKAHEAD_M = 5_000.0
    }
}

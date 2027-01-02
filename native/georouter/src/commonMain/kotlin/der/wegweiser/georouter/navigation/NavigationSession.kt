package der.wegweiser.georouter.navigation

import der.wegweiser.georouter.contracts.Coordinate
import der.wegweiser.georouter.contracts.ManeuverAction
import der.wegweiser.georouter.contracts.NavigationSessionV1
import der.wegweiser.georouter.contracts.RejoinCandidate
import der.wegweiser.georouter.contracts.RouteLocation
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.geometry.Projection

/**
 * Verwaltet die laufende Session um einen [ProgressTracker]: hält Originalauftrag,
 * aktiven Verbinder und Fortschritt getrennt. Nur der Fortschritt auf der ORIGINALroute
 * zählt; der Verbinder ist ein eigener Abschnitt.
 */
class NavigationSessionController(
    val session: NavigationSessionV1,
    private val nowMs: () -> Long
) {
    init {
        require(session.originalRoute.requestId == session.originalRequest.requestId) {
            "session route does not belong to session request"
        }
    }

    val tracker = ProgressTracker(session.originalRoute, session.progressM)
    val announcer = ManeuverAnnouncer(session.originalRoute)

    /** Aktiver Verbinder (Rückführung) oder null. */
    var connector: ValidatedRouteV1? = session.connector
        private set

    private val reached = session.reachedMandatoryStopIndices.toMutableSet()
    private var lastPosition: RouteLocation? = session.lastPosition

    private class ActiveRejoin(val tracker: ProgressTracker, val entryProgressM: Double)

    private var rejoin: ActiveRejoin? = null

    /** Reststrecke bis zum Ziel; während der Rückführung Verbinder-Rest plus Original ab Eintrittspunkt. */
    val remainingM: Double
        get() = rejoin?.let {
            (it.tracker.totalDistanceM - it.tracker.progressM) + (tracker.totalDistanceM - it.entryProgressM)
        } ?: (tracker.totalDistanceM - tracker.progressM)

    fun update(position: RouteLocation): ProgressState {
        lastPosition = position
        val now = nowMs()
        val onOriginal = tracker.update(position, now)
        val active = rejoin ?: return onOriginal

        // Von selbst auf die Originalroute zurückgekehrt: Verbinder wird nicht mehr gebraucht.
        if (!tracker.isOffRoute) {
            clearConnector()
            return onOriginal
        }
        val onConnector = active.tracker.update(position, now)
        val joinedM = joinedAt(position, active.entryProgressM)
        return when {
            onConnector.status == NavigationStatus.POSITION_UNCERTAIN -> onConnector.copy(progressM = tracker.progressM)
            onConnector.status == NavigationStatus.ARRIVED || joinedM != null -> {
                clearConnector()
                tracker.resumeAt(joinedM ?: active.entryProgressM)
            }
            // Auch den Verbinder verlassen: zurück auf Off-Route, neuer Rejoin möglich.
            onConnector.status == NavigationStatus.OFF_ROUTE -> {
                clearConnector()
                onOriginal
            }
            else -> {
                // Das ARRIVE des Verbinders ist nur der Eintrittspunkt, nicht das Ziel der Fahrt.
                val onWay = onConnector.nextManeuver?.takeIf { it.action != ManeuverAction.ARRIVE }
                val next = onWay ?: session.originalRoute.maneuvers.firstOrNull { it.distanceAlongM > active.entryProgressM }
                val connectorRestM = active.tracker.totalDistanceM - active.tracker.progressM
                onConnector.copy(
                    progressM = tracker.progressM,
                    shouldRequestRejoin = false,
                    nextManeuver = next,
                    nextManeuverInM = if (onWay != null) {
                        onConnector.nextManeuverInM
                    } else {
                        next?.let { connectorRestM + it.distanceAlongM - active.entryProgressM }
                    },
                    turnsAhead = (
                        onConnector.turnsAhead.filter { it.maneuver.action != ManeuverAction.ARRIVE } +
                            tracker.turnsFrom(active.entryProgressM, connectorRestM)
                        ).take(2),
                )
            }
        }
    }

    /**
     * Wo der Fahrer ab dem Eintrittspunkt wieder auf der Originalroute ist; sonst null. Fängt Fixes ab, die den kurzen
     * Ankunftsradius am Verbinder-Ende überspringen. Abbiegungen davor sind dann schon vorbei.
     */
    private fun joinedAt(position: RouteLocation, entryProgressM: Double): Double? =
        Projection.projectRoute(
            position = Coordinate(position.lat, position.lng),
            geometry = session.originalRoute.geometry,
            minProgressM = entryProgressM,
            maxProgressM = entryProgressM + ENTRY_WINDOW_M,
        )?.takeIf { it.distanceM < ProgressTracker.ON_ROUTE_M }?.progressM

    /**
     * Startet die geführte Rückführung über [validated] zum Eintrittspunkt [entryProgressM] der
     * Originalroute. Nur im bestätigten Off-Route-Zustand; sonst false ohne Zustandsänderung.
     */
    fun startRejoin(validated: ValidatedRouteV1, entryProgressM: Double): Boolean {
        require(entryProgressM.isFinite() && entryProgressM in 0.0..tracker.totalDistanceM) {
            "rejoin entry $entryProgressM outside route"
        }
        if (!tracker.isOffRoute) return false
        setConnector(validated)
        rejoin = ActiveRejoin(ProgressTracker(validated), entryProgressM)
        return true
    }

    /** Setzt einen validierten Verbinder; beendet ihn später über [clearConnector]. */
    fun setConnector(validated: ValidatedRouteV1) {
        require(validated.geometry.isNotEmpty()) { "connector must have geometry" }
        connector = validated
        rejoin = null
    }

    fun clearConnector() {
        connector = null
        rejoin = null
        tracker.finishRejoin()
    }

    /** Rejoin-Kandidaten unter Beachtung des nächsten unerledigten Pflichtstopps. */
    fun rejoinCandidates(nextMandatoryStopM: Double?): List<RejoinCandidate> =
        tracker.rejoinCandidates(nextMandatoryStopM)

    fun markMandatoryStopReached(index: Int) {
        require(index in session.originalRequest.mandatoryStops.indices) { "stop index $index out of range" }
        reached.add(index)
    }

    /** Erzeugt eine aktualisierte, unveränderliche Session (z. B. zur Persistenz). */
    fun snapshot(): NavigationSessionV1 = session.copy(
        progressM = tracker.progressM,
        reachedMandatoryStopIndices = reached.sorted(),
        lastPosition = lastPosition,
        connector = connector
    )

    private companion object {
        const val ENTRY_WINDOW_M = 100.0
    }
}

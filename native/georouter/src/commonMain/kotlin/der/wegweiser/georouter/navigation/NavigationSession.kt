package der.wegweiser.georouter.navigation

import der.wegweiser.georouter.contracts.NavigationSessionV1
import der.wegweiser.georouter.contracts.RejoinCandidate
import der.wegweiser.georouter.contracts.RouteLocation
import der.wegweiser.georouter.contracts.ValidatedRouteV1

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

    fun update(position: RouteLocation): ProgressState {
        lastPosition = position
        return tracker.update(position, nowMs())
    }

    /** Setzt einen validierten Verbinder; beendet ihn später über [clearConnector]. */
    fun setConnector(validated: ValidatedRouteV1) {
        require(validated.geometry.isNotEmpty()) { "connector must have geometry" }
        connector = validated
    }

    fun clearConnector() {
        connector = null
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
}

package de.wegweiser.app.planning

import de.wegweiser.app.ui.Proximity
import der.wegweiser.georouter.contracts.ManeuverAction
import der.wegweiser.georouter.contracts.ManeuverV1
import der.wegweiser.georouter.navigation.NavigationStatus
import der.wegweiser.georouter.navigation.ProgressState

/** Die eine Aussage, die beim Fahren oben steht (ohne Android, JVM-testbar). */
internal sealed interface RideHint {
    data object NoFix : RideHint
    data object RejoinTaken : RideHint
    data object SignalLost : RideHint
    data object Uncertain : RideHint
    data object Arrived : RideHint
    data object Follow : RideHint
    data class OffRoute(val distanceM: Double?) : RideHint
    /**
     * [atM]: Lage auf der Route; unterscheidet aufeinanderfolgende Abbiegungen mit gleichem Text.
     * [then]: nur für die Ansage; Abbiegung, die so dicht folgt, dass eine eigene zu spät käme.
     */
    data class Turn(val action: ManeuverAction, val instruction: String, val inM: Double?, val atM: Double? = null, val then: ManeuverV1? = null) : RideHint
}

/** Ohne aktuelle Fixes ([stale]) ist alles Weitere veraltet. Bestätigtes Off-Route geht vor; ohne sichere Position nie eine Abbiegung zeigen. */
internal fun rideHint(progress: ProgressState?, offRoute: Boolean, stale: Boolean = false, rejoinTaken: Boolean = false): RideHint {
    val next = progress?.nextManeuver
    return when {
        // Angekommen bleibt angekommen, auch im Keller ohne Empfang.
        !offRoute && progress?.status == NavigationStatus.ARRIVED -> RideHint.Arrived
        stale -> RideHint.SignalLost
        offRoute -> RideHint.OffRoute(progress?.distanceFromRouteM)
        progress == null && rejoinTaken -> RideHint.RejoinTaken
        progress == null -> RideHint.NoFix
        progress.status == NavigationStatus.POSITION_UNCERTAIN -> RideHint.Uncertain
        next != null -> RideHint.Turn(next.action, next.instruction, progress.nextManeuverInM, next.distanceAlongM)
        else -> RideHint.Follow
    }
}

/** Was davon zu sagen ist: Ein „geradeaus“ kurz vor einer Abbiegung steht in der Anzeige, darf sie aber nicht verschweigen. */
internal fun RideHint.spoken(progress: ProgressState?): RideHint {
    if (this !is RideHint.Turn) return this
    val turns = progress?.turnsAhead.orEmpty()
    val (next, inM) = turns.firstOrNull() ?: return RideHint.Follow
    // Die Ankunft meldet sich selbst.
    val then = turns.getOrNull(1)?.takeIf { it.inM - inM <= Proximity.CLOSE_M && it.maneuver.action != ManeuverAction.ARRIVE }
    return RideHint.Turn(next.action, next.instruction, inM, next.distanceAlongM, then?.maneuver)
}

/** Titel und Text der Benachrichtigung; eine Abbiegung erst, wenn sie wirklich als Nächstes ansteht. */
internal fun rideNotice(hint: RideHint, remaining: String): Pair<String, String> = when (hint) {
    is RideHint.Turn -> when {
        Proximity.of(hint.inM) == Proximity.FAR -> "Der Route folgen"
        hint.action == ManeuverAction.ARRIVE -> "Gleich am Ziel"
        else -> hint.instruction
    } to remaining
    RideHint.Follow -> "Der Route folgen" to remaining
    is RideHint.OffRoute -> "Neben der Route" to "Öffne die App und such den Weg zurück"
    RideHint.RejoinTaken -> "Zurück zur Route" to remaining
    RideHint.NoFix -> "Warte auf GPS" to "Position noch unbekannt"
    RideHint.SignalLost -> "Kein GPS-Signal" to "Nächste Abbiegung unbekannt"
    RideHint.Uncertain -> "GPS ungenau" to "Nächste Abbiegung gerade nicht sicher"
    RideHint.Arrived -> "Ziel erreicht" to "Du kannst die Fahrt beenden"
}

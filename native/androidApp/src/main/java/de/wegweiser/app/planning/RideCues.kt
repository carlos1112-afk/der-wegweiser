package de.wegweiser.app.planning

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import de.wegweiser.app.ui.Proximity
import der.wegweiser.georouter.contracts.ManeuverAction

/** Ereignisse, die man ohne Hinsehen spüren soll. */
internal enum class Cue { ROUTE_FOUND, INPUT_REJECTED, TURN_CLOSE, OFF_ROUTE, ARRIVED, CONFIRM_END }

/**
 * Entscheidet, wann beim Fahren ein Hinweis fällig ist: je Ereignis genau einmal (ohne Android, JVM-testbar).
 * Die erste Aussage einer Anzeige ist nie ein Ereignis; wer die Seite öffnet, sieht sie ohnehin.
 */
internal class RideCues {
    private var started = false
    private var offRoute = false
    private var arrived = false
    private var turn: RideHint.Turn? = null
    private var turnDone = false

    fun next(hint: RideHint): Cue? {
        val first = !started
        started = true
        val cue = when (hint) {
            is RideHint.Turn -> {
                offRoute = false
                turnClose(hint)
            }
            is RideHint.OffRoute -> Cue.OFF_ROUTE.takeIf { !offRoute }.also { offRoute = true }
            RideHint.Arrived -> {
                offRoute = false
                Cue.ARRIVED.takeIf { !arrived }.also { arrived = true }
            }
            RideHint.Follow, RideHint.RejoinTaken -> null.also { offRoute = false }
            // Ohne verlässliche Position ändert sich nichts; ein kurzer Aussetzer ist kein neues Ereignis.
            RideHint.NoFix, RideHint.SignalLost, RideHint.Uncertain -> null
        }
        return cue.takeUnless { first }
    }

    private fun turnClose(hint: RideHint.Turn): Cue? {
        val before = turn
        val now = hint.inM ?: return null
        // Zur selben Abbiegung schrumpft die Entfernung nur; wächst sie, ist es die nächste mit gleichem Text.
        val same = before != null && before.action == hint.action && before.instruction == hint.instruction && now <= (before.inM ?: now) + 1.0
        if (!same) turnDone = false
        turn = hint
        // Die Ankunft meldet sich selbst.
        val close = hint.action != ManeuverAction.ARRIVE && Proximity.urgency(hint.action, now) == Proximity.CLOSE
        if (turnDone || !close) return null
        turnDone = true
        return Cue.TURN_CLOSE
    }
}

/** Über die Ansicht ausgelöst: braucht keine Berechtigung und folgt der Systemeinstellung für Vibration. */
internal fun View.feel(cue: Cue) {
    val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
    performHapticFeedback(
        when (cue) {
            Cue.ROUTE_FOUND, Cue.ARRIVED -> if (modern) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS
            Cue.OFF_ROUTE, Cue.INPUT_REJECTED -> if (modern) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
            Cue.TURN_CLOSE -> HapticFeedbackConstants.LONG_PRESS
            Cue.CONFIRM_END -> HapticFeedbackConstants.CONTEXT_CLICK
        },
    )
}

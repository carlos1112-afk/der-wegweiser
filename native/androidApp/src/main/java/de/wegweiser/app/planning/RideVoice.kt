package de.wegweiser.app.planning

import de.wegweiser.app.ui.Format
import de.wegweiser.app.ui.Proximity
import der.wegweiser.georouter.contracts.ManeuverAction
import der.wegweiser.georouter.contracts.ManeuverV1

/**
 * Entscheidet, was beim Fahren wann gesagt wird (ohne Android, JVM-testbar). Je Abbiegung höchstens zweimal: einmal
 * mit Entfernung zum Einordnen, einmal kurz davor. Gesagt wird nur, was die Anzeige gerade auch sicher weiß.
 */
internal class RideVoice {
    /** [after]: erst nach der laufenden Ansage, weil beide zusammengehören. */
    data class Line(val text: String, val after: Boolean = false)

    private var turn: Pair<Double?, String>? = null
    private var told: Pair<Double?, String>? = null
    private var announced = false
    private var done = false
    private var greeted = false
    private var offRoute = false
    private var lost = false
    private var arrived = false

    /** [onWayBack]: Der Fahrer folgt dem gewählten Weg zurück, ist also noch nicht wieder auf der Route. */
    fun next(hint: RideHint, onWayBack: Boolean = false): Line? {
        if (onWayBack) {
            offRoute = false
            arrived = false
        }
        // Am Ziel ist alles gesagt: Der Weg vom Ziel in den Hof ist kein Verfahren.
        if (arrived) return null
        return when (hint) {
            is RideHint.Turn -> {
                val back = offRoute
                settle()
                val line = turn(hint)
                if (back) Line(listOfNotNull(BACK, line?.text).joinToString(" ")) else line
            }
            RideHint.Follow -> Line(BACK).takeIf { offRoute }.also { settle() }
            // Danach zählt jede Abbiegung neu, auch die zuletzt angesagte.
            is RideHint.OffRoute -> Line("Du bist neben der Route.").takeIf { !offRoute }.also { offRoute = true; lost = false; turn = null; told = null }
            RideHint.Arrived -> Line("Du hast dein Ziel erreicht.").also { settle(); arrived = true }
            RideHint.SignalLost -> Line("Kein GPS-Signal.").takeIf { !lost }.also { lost = true }
            RideHint.NoFix, RideHint.Uncertain, RideHint.RejoinTaken -> null
        }
    }

    private fun settle() {
        offRoute = false
        lost = false
    }

    private fun turn(hint: RideHint.Turn): Line? {
        val inM = hint.inM?.takeIf { it.isFinite() } ?: return null
        val key = hint.atM to hint.instruction
        if (key != turn) {
            turn = key
            // Schon zusammen mit der vorigen gesagt: Noch einmal klänge es wie eine weitere Abbiegung.
            done = key == told
            announced = false
            if (done) return hint.then?.let { Line("Danach: ${follow(it)}", after = true) }
        }
        return when {
            done -> null
            hint.action != ManeuverAction.ARRIVE && Proximity.of(inM) == Proximity.CLOSE -> {
                done = true
                "${sentence(hint.instruction)}${hint.then?.let { " Dann: ${follow(it)}" }.orEmpty()}"
            }
            // Zu dicht vor der zweiten Ansage lohnt die erste nicht. Die erste der Fahrt kommt sofort, dann weiß man, dass es geht.
            !announced && (!greeted || inM in EARLY_FROM_M..Proximity.NEAR_M) -> {
                announced = true
                val far = Format.spoken(Format.distance(inM)) + "n"
                if (hint.action == ManeuverAction.ARRIVE) "In $far erreichst du dein Ziel." else "In $far: ${sentence(hint.instruction)}"
            }
            else -> null
        }?.let { greeted = true; Line(it) }
    }

    private fun follow(next: ManeuverV1): String {
        told = next.distanceAlongM to next.instruction
        return sentence(next.instruction)
    }

    /** Ein Schrägstrich in Straßennamen würde vorgelesen. */
    private fun sentence(instruction: String): String = instruction.trim().trimEnd('.').replace("/", ", ") + "."

    private companion object {
        const val BACK = "Wieder auf der Route."
        const val EARLY_FROM_M = Proximity.CLOSE_M + 40.0
    }
}

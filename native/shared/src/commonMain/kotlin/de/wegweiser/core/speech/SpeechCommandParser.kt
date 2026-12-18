package de.wegweiser.core.speech

/**
 * Deterministic speech command parsing (no AI needed for commands).
 * Free dialog goes through AI proposal gate; commands stay local and explicit.
 */
object SpeechCommandParser {
    enum class Command {
        START_NAVIGATION,
        STOP_NAVIGATION,
        REPORT_STATUS,
        ZOOM_IN,
        ZOOM_OUT,
        CANCEL,
        UNKNOWN,
    }

    data class Parsed(val command: Command, val confidence: Float)

    fun parse(utterance: String): Parsed {
        val t = utterance.trim().lowercase()
        if (t.isEmpty()) return Parsed(Command.UNKNOWN, 0f)

        val table: List<Pair<Command, List<String>>> = listOf(
            Command.START_NAVIGATION to listOf(
                "start navigation", "starte navigation", "navigation starten", "los geht's", "los gehts",
            ),
            Command.STOP_NAVIGATION to listOf(
                "stop navigation", "stoppe navigation", "navigation beenden", "navigation stoppen",
            ),
            Command.REPORT_STATUS to listOf(
                "wie ist mein status", "status bericht", "wie weit noch", "reststrecke", "akku status",
            ),
            Command.ZOOM_IN to listOf("zoom rein", "zoom in", "näher"),
            Command.ZOOM_OUT to listOf("zoom raus", "zoom out", "weiter weg"),
            Command.CANCEL to listOf("abbrechen", "cancel", "stopp", "stop"),
        )

        for ((cmd, patterns) in table) {
            if (patterns.any { t == it }) return Parsed(cmd, 1.0f)
            if (patterns.any { t.startsWith(it) }) return Parsed(cmd, 0.8f)
        }
        return Parsed(Command.UNKNOWN, 0f)
    }
}

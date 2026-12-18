package de.wegweiser.core.speech

/**
 * B3: Pure Dispatch-Logik. Mappt ein geparstes Kommando auf eine Aktion, die die Shell/FGS
 * ausfuehrt. Unter MIN_CONFIDENCE wird nicht gehandelt (fail-closed). Ohne Hardware testbar.
 */
sealed class SpeechAction {
    object Start : SpeechAction()
    object Stop : SpeechAction()
    object Status : SpeechAction()
    object ZoomIn : SpeechAction()
    object ZoomOut : SpeechAction()
    object Cancel : SpeechAction()
    object None : SpeechAction()
}

object SpeechCommandDispatcher {
    const val MIN_CONFIDENCE = 0.8f

    fun dispatch(parsed: SpeechCommandParser.Parsed): SpeechAction {
        if (parsed.confidence < MIN_CONFIDENCE) return SpeechAction.None
        return when (parsed.command) {
            SpeechCommandParser.Command.START_NAVIGATION -> SpeechAction.Start
            SpeechCommandParser.Command.STOP_NAVIGATION -> SpeechAction.Stop
            SpeechCommandParser.Command.REPORT_STATUS -> SpeechAction.Status
            SpeechCommandParser.Command.ZOOM_IN -> SpeechAction.ZoomIn
            SpeechCommandParser.Command.ZOOM_OUT -> SpeechAction.ZoomOut
            SpeechCommandParser.Command.CANCEL -> SpeechAction.Cancel
            SpeechCommandParser.Command.UNKNOWN -> SpeechAction.None
        }
    }

    fun dispatch(utterance: String): SpeechAction = dispatch(SpeechCommandParser.parse(utterance))
}
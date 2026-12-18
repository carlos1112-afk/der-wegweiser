package de.wegweiser.core.speech

import kotlin.test.Test
import kotlin.test.assertEquals

class SpeechCommandDispatcherTest {
    @Test
    fun exactCommandsMapToActions() {
        assertEquals(SpeechAction.Start, SpeechCommandDispatcher.dispatch("navigation starten"))
        assertEquals(SpeechAction.Stop, SpeechCommandDispatcher.dispatch("navigation beenden"))
        assertEquals(SpeechAction.Status, SpeechCommandDispatcher.dispatch("wie weit noch"))
        assertEquals(SpeechAction.ZoomIn, SpeechCommandDispatcher.dispatch("zoom rein"))
        assertEquals(SpeechAction.ZoomOut, SpeechCommandDispatcher.dispatch("zoom raus"))
        assertEquals(SpeechAction.Cancel, SpeechCommandDispatcher.dispatch("abbrechen"))
    }

    @Test
    fun unknownStaysNone() {
        assertEquals(SpeechAction.None, SpeechCommandDispatcher.dispatch("irgendein freitext"))
        assertEquals(SpeechAction.None, SpeechCommandDispatcher.dispatch(""))
    }

    @Test
    fun prefixConfidenceStillActs() {
        // startsWith -> 0.8 >= MIN_CONFIDENCE
        assertEquals(SpeechAction.Start, SpeechCommandDispatcher.dispatch("navigation starten bitte"))
    }

    @Test
    fun belowConfidenceDoesNotAct() {
        val low = SpeechCommandParser.Parsed(SpeechCommandParser.Command.START_NAVIGATION, 0.5f)
        assertEquals(SpeechAction.None, SpeechCommandDispatcher.dispatch(low))
    }
}
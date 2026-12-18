package de.wegweiser.core.speech

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpeechCommandParserTest {
    @Test
    fun exactGermanCommandsMapDeterministically() {
        assertEquals(
            SpeechCommandParser.Command.START_NAVIGATION,
            SpeechCommandParser.parse("Navigation starten").command,
        )
        assertEquals(
            SpeechCommandParser.Command.STOP_NAVIGATION,
            SpeechCommandParser.parse("stoppe Navigation").command,
        )
        assertEquals(
            SpeechCommandParser.Command.REPORT_STATUS,
            SpeechCommandParser.parse("Wie weit noch?").command,
        )
    }

    @Test
    fun unknownStaysUnknown() {
        assertEquals(
            SpeechCommandParser.Command.UNKNOWN,
            SpeechCommandParser.parse("erzähl mir einen witz").command,
        )
        assertEquals(0f, SpeechCommandParser.parse("").confidence)
    }

    @Test
    fun confidenceHighForExactMatch() {
        assertTrue(SpeechCommandParser.parse("navigation starten").confidence >= 0.99f)
    }
}

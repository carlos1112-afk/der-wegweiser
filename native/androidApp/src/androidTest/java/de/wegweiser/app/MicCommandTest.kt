package de.wegweiser.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.wegweiser.app.device.AndroidSpeechPort
import de.wegweiser.core.device.SpeechResult
import de.wegweiser.core.speech.SpeechCommandParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Listens via the real SpeechRecognizer while the host injects a TTS WAV into the virtual mic
 * over emulator gRPC injectAudio. Host watches logcat for WEGWEISER_MIC_READY before injecting.
 */
@RunWith(AndroidJUnit4::class)
class MicCommandTest {
    @Test
    fun recognizesInjectedCommand() {
        val args = InstrumentationRegistry.getArguments()
        val expected = args.getString("expected") ?: "START_NAVIGATION"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val port = AndroidSpeechPort(context)
        android.util.Log.i("WegweiserMic", "WEGWEISER_MIC_READY " + expected)
        val result = runBlocking { port.listenOnce() }
        android.util.Log.i("WegweiserMic", "WEGWEISER_MIC_RESULT " + result)
        assertTrue("recognizer unavailable: " + result, result is SpeechResult.Heard)
        val heard = (result as SpeechResult.Heard).text
        val parsed = SpeechCommandParser.parse(heard)
        android.util.Log.i("WegweiserMic", "WEGWEISER_MIC_PARSED heard='" + heard + "' command=" + parsed.command)
        assertEquals(expected, parsed.command.name)
        port.shutdown()
    }
}

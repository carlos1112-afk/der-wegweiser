package de.wegweiser.app

import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Generates German command WAVs with the on-device Google TTS engine. Host pulls them for mic injection. */
@RunWith(AndroidJUnit4::class)
class TtsFixtureTest {
    @Test
    fun generateCommandWavs() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val outDir = File(context.filesDir, "tts").apply { mkdirs() }
        val commands = mapOf(
            "start" to "Navigation starten",
            "stop" to "Navigation beenden",
            "status" to "Wie weit noch",
            "unknown" to "Erzähl mir einen Witz",
        )
        val latch = CountDownLatch(commands.size)
        val tts = TextToSpeech(context) { }
        var ready = false
        for (i in 0 until 50) {
            if (tts.setLanguage(Locale.GERMANY) >= TextToSpeech.LANG_AVAILABLE) { ready = true; break }
            Thread.sleep(200)
        }
        assertTrue("TTS German not available", ready)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { latch.countDown() }
            @Deprecated("deprecated") override fun onError(utteranceId: String?) { latch.countDown() }
        })
        commands.forEach { (name, text) ->
            val file = File(outDir, name + ".wav")
            val params = android.os.Bundle()
            tts.synthesizeToFile(text, params, file, "wav-" + name)
        }
        assertTrue("TTS synthesis timeout", latch.await(60, TimeUnit.SECONDS))
        tts.shutdown()
        commands.keys.forEach { name ->
            val f = File(outDir, name + ".wav")
            android.util.Log.i("WegweiserTts", "WAV " + f.absolutePath + " size=" + f.length())
            assertTrue("missing/empty wav " + name, f.exists() && f.length() > 1000)
        }
    }
}

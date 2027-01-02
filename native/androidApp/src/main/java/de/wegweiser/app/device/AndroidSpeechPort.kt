package de.wegweiser.app.device

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import de.wegweiser.core.device.SpeechPort
import de.wegweiser.core.device.SpeechResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/**
 * System Speech-to-Text + TTS with audio focus. Where the WebView was dead, this is the real bridge.
 * Falls back honestly: speak() false / listenOnce() null-with-reason when unavailable.
 */
/** [onFailed]: Eine schon angenommene Ansage ließ sich doch nicht sprechen, etwa weil die Stimme erst geladen werden muss. */
class AndroidSpeechPort(private val context: Context, private val onFailed: () -> Unit = {}) : SpeechPort {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var tts: TextToSpeech? = null
    private var ttsInit: CompletableDeferred<Boolean>? = null
    private var focusRequest: AudioFocusRequest? = null
    private var current: String? = null
    private val main = Handler(Looper.getMainLooper())

    /** Schon beim Fahrtbeginn aufrufen: Die Sprachausgabe braucht einen Moment zum Starten. */
    fun warmUp(): CompletableDeferred<Boolean> {
        ttsInit?.let { return it }
        val ready = CompletableDeferred<Boolean>()
        ttsInit = ready
        tts = TextToSpeech(context) { status -> ready.complete(status == TextToSpeech.SUCCESS && prepare()) }
        return ready
    }

    /** false ohne deutsche Stimme: Eine andere läse deutsche Ansagen unverständlich vor. */
    private fun prepare(): Boolean {
        val engine = tts ?: return false
        if (engine.setLanguage(Locale.GERMANY) < TextToSpeech.LANG_AVAILABLE) return false
        engine.setAudioAttributes(GUIDANCE)
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) = finished(utteranceId)
            override fun onStop(utteranceId: String?, interrupted: Boolean) = finished(utteranceId)
            override fun onError(utteranceId: String?, errorCode: Int) = finished(utteranceId, failed = true)
            @Deprecated("Deprecated in Java") override fun onError(utteranceId: String?) = finished(utteranceId, failed = true)
        })
        return true
    }

    /** Kommt aus einem Thread der Sprachausgabe. Nur die jüngste Ansage gibt die Musik wieder frei. */
    private fun finished(utteranceId: String?, failed: Boolean = false) {
        main.post {
            if (utteranceId != current) return@post
            abandonFocus()
            if (failed) onFailed()
        }
    }

    override suspend fun speak(text: String, queue: Boolean): Boolean {
        // A11: auf die asynchrone TTS-Init warten, statt den ersten Befehl stumm scheitern zu lassen.
        val ready = withTimeoutOrNull(TTS_INIT_TIMEOUT_MS) { warmUp().await() }
        // Beim nächsten Mal neu versuchen: Eine Stimme lässt sich auch während der Fahrt nachladen.
        if (ready == false) shutdown()
        if (ready != true) return false
        // Nicht in ein Gespräch hineinreden.
        if (audioManager.mode != AudioManager.MODE_NORMAL) return true
        // Ohne Fokus wird die Musik nicht leiser, die Ansage kommt trotzdem.
        if (focusRequest == null) focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(GUIDANCE).build()
        focusRequest?.let(audioManager::requestAudioFocus)
        val id = "wegweiser-${System.nanoTime()}"
        current = id
        val started = tts?.speak(text, if (queue) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS
        // Der Sprachdienst kann abstürzen; die nächste Ansage startet ihn neu.
        if (!started) shutdown()
        return started
    }

    /** Laufende Ansage abbrechen. */
    fun silence() {
        tts?.stop()
        abandonFocus()
    }

    private fun abandonFocus() {
        focusRequest?.let(audioManager::abandonAudioFocusRequest)
        focusRequest = null
    }

    @Suppress("DEPRECATION")
    override suspend fun listenOnce(): SpeechResult? {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            return SpeechResult.Unavailable("recognizer_not_available")
        }
        return withTimeoutOrNull(25_000) {
            withContext(Dispatchers.Main) {
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
            try {
                suspendCancellableCoroutine { cont ->
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.GERMANY.toString())
                    }
                    recognizer.setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {}
                        override fun onBeginningOfSpeech() {}
                        override fun onRmsChanged(rmsdB: Float) {}
                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() {}
                        override fun onError(error: Int) {
                            if (cont.isActive) cont.resume(SpeechResult.Unavailable("recognizer_error_$error"))
                        }
                        override fun onResults(results: Bundle?) {
                            val text = results
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                            val conf = results
                                ?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
                                ?.firstOrNull()
                            if (cont.isActive) {
                                cont.resume(text?.let { SpeechResult.Heard(it, conf) } ?: SpeechResult.Unavailable("no_result"))
                            }
                        }
                        override fun onPartialResults(partialResults: Bundle?) {}
                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                    recognizer.startListening(intent)
                }
            } finally {
                recognizer.cancel()
                recognizer.destroy()
            }
            }
        } ?: SpeechResult.Unavailable("recognizer_timeout")
    }

    fun shutdown() {
        silence()
        tts?.shutdown()
        tts = null
        ttsInit?.complete(false)
        ttsInit = null
    }

    companion object {
        const val TTS_INIT_TIMEOUT_MS = 3_000L

        private val GUIDANCE = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }
}

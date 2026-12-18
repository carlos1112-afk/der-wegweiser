package de.wegweiser.app.device

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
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
class AndroidSpeechPort(private val context: Context) : SpeechPort {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsInit: CompletableDeferred<Boolean>? = null
    private var focusRequest: AudioFocusRequest? = null

    private fun ensureTts() {
        if (tts != null) return
        val deferred = CompletableDeferred<Boolean>()
        ttsInit = deferred
        tts = TextToSpeech(context) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) {
                tts?.language = Locale.GERMANY
            }
            deferred.complete(ttsReady)
        }
    }

    private fun requestFocus(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .build()
            focusRequest = req
            audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                null,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    private fun abandonFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(null)
        }
    }

    override suspend fun speak(text: String, queue: Boolean): Boolean {
        ensureTts()
        // A11: auf die asynchrone TTS-Init warten, statt den ersten Befehl stumm scheitern zu lassen.
        val ready = ttsReady || (withTimeoutOrNull(TTS_INIT_TIMEOUT_MS) { ttsInit?.await() } == true)
        if (!ready) return false
        requestFocus()
        val result = tts?.speak(
            text,
            if (queue) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH,
            null,
            "wegweiser-${System.nanoTime()}",
        )
        return result == TextToSpeech.SUCCESS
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
                abandonFocus()
            }
            }
        } ?: SpeechResult.Unavailable("recognizer_timeout")
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        ttsReady = false
        ttsInit?.complete(false)
        ttsInit = null
        abandonFocus()
    }

    companion object {
        const val TTS_INIT_TIMEOUT_MS = 3_000L
    }
}

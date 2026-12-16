package com.jarvis.ai.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Microphone in, voice out. It listens only after the user taps Speak,
 * never saves audio, and must be used from the main thread.
 */
class VoiceController(
    private val context: Context,
    private val onListening: (Boolean) -> Unit,
    private val onLevel: (Float) -> Unit,
    private val onText: (String) -> Unit,
    private val onProblem: (String) -> Unit
) {
    private var recognizer: SpeechRecognizer? = null
    private var ready = false
    private val speaker: TextToSpeech = TextToSpeech(context) { status ->
        ready = status == TextToSpeech.SUCCESS
    }

    fun listen() {
        stop()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onProblem("Is phone par speech service nahi mili. Google app install ya enable karo.")
            return
        }
        val session = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = session
        session.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                if (session != recognizer) return
                val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                finish()
                if (heard.isNullOrBlank()) onProblem("Kuch sunai nahi diya.") else onText(heard)
            }

            override fun onError(error: Int) {
                if (session != recognizer) return
                finish()
                onProblem(
                    when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Samajh nahi aaya. Dobara bolo."
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Internet check karo, phir bolo."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                            "Mic permission chahiye, JARVIS aur Google app dono ko."
                        else -> "Mic mein dikkat aayi (code $error)."
                    }
                )
            }

            override fun onRmsChanged(rmsdB: Float) {
                if (session == recognizer) onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
            }

            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        // Indian English writes Hinglish in English letters, which our commands understand.
        session.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
        )
        onListening(true)
    }

    fun speak(text: String) {
        if (!ready) return
        speaker.language = Locale("en", "IN")
        speaker.speak(text, TextToSpeech.QUEUE_FLUSH, null, "reply")
    }

    /** Stops listening and speaking. */
    fun stop() {
        speaker.stop()
        recognizer?.cancel()
        finish()
    }

    fun release() {
        stop()
        speaker.shutdown()
    }

    private fun finish() {
        recognizer?.destroy()
        recognizer = null
        onListening(false)
        onLevel(0f)
    }
}

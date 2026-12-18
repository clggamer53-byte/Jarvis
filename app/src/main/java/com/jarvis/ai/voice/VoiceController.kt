package com.jarvis.ai.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import com.jarvis.ai.data.Prefs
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
            onProblem("No speech service on this phone. Install or enable the Google app.")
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
                if (heard.isNullOrBlank()) onProblem("I did not hear anything.") else onText(heard)
            }

            override fun onError(error: Int) {
                if (session != recognizer) return
                finish()
                onProblem(
                    when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "I did not catch that. Please try again."
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Check your internet, then try again."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                            "Microphone permission is needed for JARVIS and the Google app."
                        else -> "Microphone problem (code $error)."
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
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Prefs(context).speechLanguage)
        )
        onListening(true)
    }

    fun speak(text: String) {
        if (!ready) return
        Speech.prepare(speaker, text)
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

/** Picks the voice language for a reply. */
object Speech {
    fun prepare(engine: TextToSpeech, text: String) {
        val hindi = text.any { it in '\u0900'..'\u097F' }
        val wanted = if (hindi) Locale("hi", "IN") else Locale("en", "IN")
        if (engine.setLanguage(wanted) < 0) engine.setLanguage(Locale("en", "IN"))
    }
}

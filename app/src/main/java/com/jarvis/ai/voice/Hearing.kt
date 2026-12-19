package com.jarvis.ai.voice

import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.jarvis.ai.data.Prefs

/** Settings that make speech recognition catch more of what you say, plus the "maybe it heard" alternatives. */
object Hearing {
    /** Other things the recognizer thought it heard for the last sentence. The AI uses them to fix mishearings. */
    @Volatile var alternatives: List<String> = emptyList()

    fun intent(prefs: Prefs): Intent {
        val main = prefs.speechLanguage
        val other = if (main.startsWith("hi")) "en-IN" else "hi-IN"
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, main)
            // Hindi and English mixed in one sentence.
            .putExtra(RecognizerIntent.EXTRA_ADDITIONAL_LANGUAGES, arrayOf(other))
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            // Wait a little longer before deciding you have finished, so sentences are not cut off.
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            .putExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, arrayListOf("Jarvis", "WhatsApp", "YouTube", "Spotify", "Instagram"))
    }

    /** Remembers the other guesses and returns the best one. */
    fun best(results: Bundle?): String? {
        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty().filter { it.isNotBlank() }
        alternatives = list.drop(1).take(3)
        return list.firstOrNull()
    }
}

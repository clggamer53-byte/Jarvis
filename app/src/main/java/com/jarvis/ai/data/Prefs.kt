package com.jarvis.ai.data

import android.content.Context

/** Small settings kept on the phone. */
class Prefs(context: Context) {
    private val store = context.getSharedPreferences("jarvis", Context.MODE_PRIVATE)

    var wakePhrase: String
        get() = store.getString("wake", "hey jarvis") ?: "hey jarvis"
        set(value) = store.edit().putString("wake", value).apply()

    /** Ask for fingerprint or screen lock when opening the app. */
    var appLock: Boolean
        get() = store.getBoolean("applock", false)
        set(value) = store.edit().putBoolean("applock", value).apply()

    /** "en-IN" or "hi-IN". */
    var speechLanguage: String
        get() = store.getString("speech", "en-IN") ?: "en-IN"
        set(value) = store.edit().putString("speech", value).apply()

    /** The overlay permission screen was already shown once. */
    var overlayAsked: Boolean
        get() = store.getBoolean("overlayasked", false)
        set(value) = store.edit().putBoolean("overlayasked", value).apply()

    /** Natural human voice from Gemini (falls back to the phone voice). */
    var humanVoice: Boolean
        get() = store.getBoolean("human", true)
        set(value) = store.edit().putBoolean("human", value).apply()

    /** Gemini voice name. Charon is male, Kore is female. */
    var voiceName: String
        get() = store.getString("voicename", "Charon") ?: "Charon"
        set(value) = store.edit().putString("voicename", value).apply()

    /** When on, only the registered voice can wake JARVIS. */
    var voiceLock: Boolean
        get() = store.getBoolean("lock", false)
        set(value) = store.edit().putBoolean("lock", value).apply()
}

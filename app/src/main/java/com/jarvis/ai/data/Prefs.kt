package com.jarvis.ai.data

import android.content.Context

/** Small settings kept on the phone. */
class Prefs(context: Context) {
    private val store = context.getSharedPreferences("jarvis", Context.MODE_PRIVATE)

    var wakePhrase: String
        get() = store.getString("wake", "hey jarvis") ?: "hey jarvis"
        set(value) = store.edit().putString("wake", value).apply()

    /** When on, only the registered voice can wake JARVIS. */
    var voiceLock: Boolean
        get() = store.getBoolean("lock", false)
        set(value) = store.edit().putBoolean("lock", value).apply()
}

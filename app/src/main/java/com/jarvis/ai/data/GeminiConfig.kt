package com.jarvis.ai.data

import android.content.Context

/** The user's own free Google AI Studio key. Saved encrypted on this phone only. */
class GeminiConfig(context: Context) {
    private val store = SecureFile(context, "gemini.bin")

    fun key(): String? = store.read()?.let { String(it).trim().ifEmpty { null } }

    /** Returns an error text, or null if saved. */
    fun save(key: String): String? {
        val clean = key.trim()
        if (clean.length < 20 || clean.any { it.isWhitespace() }) return "That does not look like a Google AI key."
        store.write(clean.toByteArray())
        return null
    }

    fun clear() = store.delete()
}

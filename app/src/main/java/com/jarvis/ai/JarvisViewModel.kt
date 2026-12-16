package com.jarvis.ai

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel

data class ChatMessage(val text: String, val fromUser: Boolean)

/** Holds what the screens show. It survives screen rotation, but not closing the app. */
class JarvisViewModel : ViewModel() {
    var listening by mutableStateOf(false)
        private set

    val messages = mutableStateListOf(
        ChatMessage("Namaste! I am JARVIS. My AI brain is added in Phase 4.", fromUser = false)
    )

    val history = mutableStateListOf<String>()

    /** Phase 3 only animates. The real microphone is added in Phase 5. */
    fun toggleListening() {
        listening = !listening
    }

    fun stopListening() {
        listening = false
    }

    fun send(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        messages.add(ChatMessage(clean, fromUser = true))
        messages.add(ChatMessage("I can't answer yet. Claude is connected in Phase 4.", fromUser = false))
        history.add(0, clean)
    }

    fun clearAll() {
        messages.clear()
        history.clear()
    }
}

package com.jarvis.ai

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.jarvis.ai.brain.Command
import com.jarvis.ai.brain.CommandParser

data class ChatMessage(val text: String, val fromUser: Boolean)

data class Task(val command: String, val result: String)

/** Holds what the screens show. It survives screen rotation, but not closing the app. */
class JarvisViewModel : ViewModel() {
    var listening by mutableStateOf(false)
        private set

    val messages = mutableStateListOf(
        ChatMessage("Namaste! Try karo: battery, camera kholo, subah 7 baje alarm lagao.", fromUser = false)
    )

    val history = mutableStateListOf<Task>()

    /** Phase 3 only animates. The real microphone is added in Phase 5. */
    fun toggleListening() {
        listening = !listening
    }

    fun stopListening() {
        listening = false
    }

    /** Understands the text, runs it, and reports what really happened. */
    fun send(text: String, run: (Command) -> String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        messages.add(ChatMessage(clean, fromUser = true))
        val result = run(CommandParser.parse(clean))
        messages.add(ChatMessage(result, fromUser = false))
        history.add(0, Task(clean, result))
    }

    fun clearAll() {
        messages.clear()
        history.clear()
    }
}

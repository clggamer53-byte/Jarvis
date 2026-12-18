package com.jarvis.ai

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.jarvis.ai.brain.Conversation
import com.jarvis.ai.tools.Contact

data class ChatMessage(val text: String, val fromUser: Boolean)

data class Task(val command: String, val result: String)

/** A call (message is null) or WhatsApp action waiting for the user's tap. */
data class Confirm(val choices: List<Contact>, val message: String?)

/** Holds what the screens show. It survives screen rotation, but not closing the app. */
class JarvisViewModel : ViewModel() {
    var listening by mutableStateOf(false)

    /** How loud the voice is, from 0 to 1. */
    var level by mutableFloatStateOf(0f)

    /** Last thing heard or answered, shown on the Home screen. */
    var status by mutableStateOf("Tap Speak and say a command")

    var confirm by mutableStateOf<Confirm?>(null)

    /** Records what happened after the user tapped or picked something. */
    fun report(action: String, result: String) {
        status = result
        messages.add(ChatMessage(result, fromUser = false))
        history.add(0, Task(action, result))
    }

    val messages = mutableStateListOf(
        ChatMessage("Hello! I am JARVIS. Ask me anything or give me a command.", fromUser = false)
    )

    val history = mutableStateListOf<Task>()

    /** True while the AI is working on an answer. */
    var thinking by mutableStateOf(false)

    /** Something the user said, waiting to be answered. */
    var voiceInput by mutableStateOf<String?>(null)

    fun addUserMessage(text: String) {
        messages.add(ChatMessage(text, fromUser = true))
    }

    fun addReply(command: String, reply: String) {
        messages.add(ChatMessage(reply, fromUser = false))
        history.add(0, Task(command, reply))
    }

    fun clearAll() {
        confirm = null
        Conversation.clear()
        messages.clear()
        history.clear()
    }
}

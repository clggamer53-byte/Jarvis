package com.jarvis.ai.voice

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** What the wake word service is doing, shown on the Home screen. */
object WakeStatus {
    var running by mutableStateOf(false)
    var message by mutableStateOf("")

    /** A command from a notification tap, waiting to be run by the screen. */
    var pendingCommand by mutableStateOf<String?>(null)
}

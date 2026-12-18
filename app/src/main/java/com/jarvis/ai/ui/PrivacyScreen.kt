package com.jarvis.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun PrivacyScreen(onDeleteAll: () -> Unit) {
    var asking by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ScreenTitle("Privacy")
        InfoCard("Right now", "Mic is used only after you tap Speak. Your phone's speech service (often Google) may process that audio online. JARVIS saves no audio. Contacts are searched on the phone only when you ask to call or message. Deleting chat does not cancel reminders already set.")
        InfoCard("Stored data", "Chat and history stay in memory only. Your voice match data (if registered) is saved encrypted on this phone. Hands-free mode keeps the mic on and shows a notification; audio is analysed in memory and never saved.")
        InfoCard("Fingerprint lock", "Coming in Phase 9")
        InfoCard("Encrypted memory", "Coming in Phase 9")
        OutlinedButton(onClick = { asking = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Delete chat and history")
        }
    }

    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Delete everything?") },
            text = { Text("Chat and task history will be removed.") },
            confirmButton = {
                TextButton(onClick = { onDeleteAll(); asking = false }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { asking = false }) { Text("Cancel") }
            }
        )
    }
}

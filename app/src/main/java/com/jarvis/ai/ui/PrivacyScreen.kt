package com.jarvis.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun PrivacyScreen(
    appLock: Boolean,
    lockMessage: String,
    memory: List<String>,
    onAppLock: (Boolean) -> Unit,
    onDeleteMemory: (Int) -> Unit,
    onClearMemory: () -> Unit,
    onDeleteAll: () -> Unit
) {
    var asking by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ScreenTitle("Privacy")
        InfoCard(
            "What leaves your phone",
            "When Claude is connected, your typed or spoken command, the last few messages and the facts below are sent through your own proxy to Claude. " +
                "When Google Gemini is connected, the same data goes straight from your phone to Google, using your own free key. Your chat history is saved encrypted on this phone and is deleted with Delete everything. If you turn on notification access or screen reading, what JARVIS reads is sent to the AI only when you ask for it. Web searches, photos you choose to ask about, and the spoken reply text also go to Google; on the free tier Google may use it to improve its products. " +
                "Contacts, phone numbers, photos and files are never sent. Voice recognition uses your phone's speech service (often Google). " +
                "The wake word and voice matching run on the phone."
        )
        InfoCard(
            "Never without you",
            "JARVIS saves no audio, never sends a WhatsApp message by itself, and asks on screen before every call. " +
                "It reads files only when you pick them."
        )

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("App lock", fontSize = 16.sp)
                Text(
                    "Fingerprint, face or screen lock to open JARVIS. It does not block the hands-free wake word.",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = appLock, onCheckedChange = onAppLock)
        }
        if (lockMessage.isNotEmpty()) Text(lockMessage, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)

        InfoCard(
            "What JARVIS remembers",
            if (memory.isEmpty()) "Nothing. Say \"remember that...\" to save a fact. Saved facts are encrypted on this phone."
            else "Encrypted on this phone. Delete any item."
        )
        memory.forEachIndexed { index, fact ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(fact, Modifier.weight(1f), fontSize = 14.sp)
                TextButton(onClick = { onDeleteMemory(index) }) { Text("Delete") }
            }
        }
        if (memory.isNotEmpty()) {
            OutlinedButton(onClick = onClearMemory, modifier = Modifier.fillMaxWidth()) { Text("Delete all memory") }
        }
        InfoCard(
            "Encrypted on this phone",
            "Memory, voice match data and the AI proxy settings use a key stored in the Android Keystore. " +
                "Chat and history stay in memory only and vanish when the app closes."
        )
        OutlinedButton(onClick = { asking = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Delete chat and history")
        }
    }

    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Delete chat and history?") },
            text = { Text("The chat, task history and conversation context will be removed. Saved memory stays until you delete it above.") },
            confirmButton = {
                TextButton(onClick = { onDeleteAll(); asking = false }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { asking = false }) { Text("Cancel") }
            }
        )
    }
}

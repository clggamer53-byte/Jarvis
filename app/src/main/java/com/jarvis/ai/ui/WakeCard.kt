package com.jarvis.ai.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Settings for "Hey Jarvis" and voice matching. */
@Composable
fun WakeCard(
    running: Boolean,
    message: String,
    phrase: String,
    enrolled: Boolean,
    voiceLock: Boolean,
    enrolMessage: String,
    onRunning: (Boolean) -> Unit,
    onSavePhrase: (String) -> Unit,
    onEnrol: () -> Unit,
    onDeleteVoice: () -> Unit,
    onVoiceLock: (Boolean) -> Unit,
    speechLanguage: String,
    onSpeechLanguage: (String) -> Unit,
    onBatterySettings: () -> Unit
) {
    var draft by remember(phrase) { mutableStateOf(phrase) }
    Card(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Hands-free: \"$phrase\"", fontSize = 16.sp)
                    Text(
                        if (running) "ON. The microphone is active. $message"
                        else "OFF. The microphone is not in use.",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = running, onCheckedChange = onRunning)
            }
            OutlinedTextField(
                value = draft, onValueChange = { draft = it }, singleLine = true,
                label = { Text("Wake word (English letters)") },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            )
            OutlinedButton(
                onClick = { onSavePhrase(draft) },
                enabled = draft.isNotBlank() && draft.trim().lowercase() != phrase,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Save wake word") }

            Text(
                if (enrolled) "Your voice is registered." else "Your voice is not registered yet.",
                modifier = Modifier.padding(top = 12.dp), fontSize = 14.sp
            )
            if (enrolMessage.isNotEmpty()) Text(enrolMessage, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
            OutlinedButton(onClick = onEnrol, modifier = Modifier.fillMaxWidth()) {
                Text(if (enrolled) "Register my voice again" else "Register my voice")
            }
            if (enrolled) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    Text("Wake only for my voice", Modifier.weight(1f), fontSize = 14.sp)
                    Switch(checked = voiceLock, onCheckedChange = onVoiceLock)
                }
                OutlinedButton(onClick = onDeleteVoice, modifier = Modifier.fillMaxWidth()) {
                    Text("Delete my voice data")
                }
            }
            Text(
                "Voice matching is a convenience, not a security lock. A recording of your voice can fool it, so calls and messages still need your tap.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
            OutlinedButton(
                onClick = { onSpeechLanguage(if (speechLanguage == "hi-IN") "en-IN" else "hi-IN") },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            ) {
                Text(if (speechLanguage == "hi-IN") "Speech: Hindi (tap for English)" else "Speech: English India (tap for Hindi)")
            }
            OutlinedButton(onClick = onBatterySettings, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text("Set battery to Unrestricted (required)")
            }
        }
    }
}

/** Lets hands-free commands open apps (like Spotify) without a notification tap. */
@Composable
fun OverlayCard(allowed: Boolean, onOpenSettings: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            Text("Open apps hands-free", fontSize = 16.sp)
            Text(
                if (allowed) "Allowed. When you say Hey Jarvis, apps like Spotify, the camera and Clock open by themselves."
                else "Not allowed yet. Without this, Android makes you tap a notification to open apps after a hands-free command. Tap the button, find JARVIS AI, and allow Display over other apps.",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
                Text(if (allowed) "Change in Android settings" else "Allow in Android settings")
            }
        }
    }
}

/** The helper that presses Send in WhatsApp and call-screen buttons. Off until the user turns it on in Android. */
@Composable
fun AccessCard(enabled: Boolean, onOpenSettings: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            Text("Press buttons for me (WhatsApp Send, Hold)", fontSize = 16.sp)
            Text(
                if (enabled) "On. After you say yes, JARVIS presses Send in WhatsApp by itself. It acts only when you have just asked, and it reads and stores nothing."
                else "Off. Without it JARVIS types the WhatsApp message but you press Send. To turn it on: tap the button, open Installed apps, tap JARVIS AI, switch it on. " +
                    "If Android says Restricted setting: go to Settings > Apps > JARVIS AI, tap the three dots at the top right, choose Allow restricted settings, then try again.",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
                Text(if (enabled) "Open accessibility settings" else "Turn on in Android settings")
            }
        }
    }
}

/** Location for weather, routes and "where am I". Hands-free needs "Allow all the time". */
@Composable
fun LocationCard(onOpenSettings: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            Text("Location (GPS)", fontSize = 16.sp)
            Text(
                "Used for: where am I, weather here, routes. It is never saved or shared, only used for the question you ask. " +
                    "For hands-free use (screen off) tap the button, open Permissions > Location, and choose Allow all the time, with Use precise location on.",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) { Text("Open location permission") }
        }
    }
}

/** Lets JARVIS read recent notifications when asked. Off until the user turns it on in Android. */
@Composable
fun NotificationCard(enabled: Boolean, onOpenSettings: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            Text("Read my notifications", fontSize = 16.sp)
            Text(
                if (enabled) "On. Ask: Any new messages? JARVIS reads recent notifications only when you ask. They are kept in memory only, never saved."
                else "Off. Tap the button, choose JARVIS AI and switch it on. If Android says Restricted setting, open Settings > Apps > JARVIS AI > three dots > Allow restricted settings.",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
                Text(if (enabled) "Open notification access" else "Turn on in Android settings")
            }
        }
    }
}

/** Morning notification with weather, calendar and to-dos. */
@Composable
fun BriefCard(hour: Int, onChange: (Int) -> Unit) {
    val options = listOf(-1, 6, 7, 8, 9)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            Text("Morning brief", fontSize = 16.sp)
            Text(
                "A notification each morning with the weather, a rain warning, today's events and your to-dos. For the weather, allow Location all the time.",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = { onChange(options[(options.indexOf(hour) + 1) % options.size]) },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (hour < 0) "Off (tap to set 6 AM)" else "Every day at $hour:00 AM (tap to change)") }
        }
    }
}

/** Friend mode: a warm, human-like way of talking, with roleplay. */
@Composable
fun FriendCard(on: Boolean, onChange: (Boolean) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Friend mode", fontSize = 16.sp)
                    Text(
                        "JARVIS talks like a caring friend. You can share feelings and private things, and ask it to play a role. " +
                            "It is still an AI and will say so if you ask. What you say goes to the AI (Gemini or Claude) to get a reply. " +
                            "It is not a doctor or counsellor. In a crisis it will point you to Tele-MANAS, 14416, free, 24x7.",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                androidx.compose.material3.Switch(checked = on, onCheckedChange = onChange)
            }
        }
    }
}

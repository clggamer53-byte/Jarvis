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
    onBatterySettings: () -> Unit
) {
    var draft by remember(phrase) { mutableStateOf(phrase) }
    Card(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Hands-free: \"$phrase\"", fontSize = 16.sp)
                    Text(
                        if (running) "ON. Mic chalu hai, notification dikhegi. $message"
                        else "OFF. Mic band hai.",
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
            ) { Text("Wake word save karo") }

            Text(
                if (enrolled) "Aapki awaaz registered hai." else "Awaaz abhi registered nahi hai.",
                modifier = Modifier.padding(top = 12.dp), fontSize = 14.sp
            )
            if (enrolMessage.isNotEmpty()) Text(enrolMessage, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
            OutlinedButton(onClick = onEnrol, modifier = Modifier.fillMaxWidth()) {
                Text(if (enrolled) "Awaaz dobara register karo" else "Meri awaaz register karo")
            }
            if (enrolled) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    Text("Sirf meri awaaz par jaage", Modifier.weight(1f), fontSize = 14.sp)
                    Switch(checked = voiceLock, onCheckedChange = onVoiceLock)
                }
                OutlinedButton(onClick = onDeleteVoice, modifier = Modifier.fillMaxWidth()) {
                    Text("Meri awaaz ka data delete karo")
                }
            }
            Text(
                "Awaaz match koi suraksha lock nahi hai. Recording se dhokha ho sakta hai, " +
                    "isliye call aur message par tap phir bhi lagega.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
            OutlinedButton(onClick = onBatterySettings, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text("Battery: Unrestricted karo (zaroori)")
            }
        }
    }
}

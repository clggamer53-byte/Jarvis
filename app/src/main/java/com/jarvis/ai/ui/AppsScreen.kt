package com.jarvis.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.platform.LocalContext
import com.jarvis.ai.data.Prefs
import com.jarvis.ai.voice.Speaker
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val integrations = listOf(
    "Voice and wake word" to "Working. Hands-free card on the Home tab",
    "Alarms, camera, settings, apps" to "Working",
    "Phone calls" to "Working. Asks on screen before calling",
    "WhatsApp" to "Working. You press Send yourself",
    "YouTube" to "Share to the YouTube app with a written title and description. Direct upload through the API is not built: Google keeps those videos private until your app passes an audit"
)

/** The app integrations dashboard. */
@Composable
fun AppsScreen(
    connected: Boolean,
    smart: Boolean,
    message: String,
    onSave: (url: String, token: String, smart: Boolean) -> Unit,
    onDisconnect: () -> Unit,
    onTest: () -> Unit,
    geminiConnected: Boolean,
    geminiMessage: String,
    onGeminiSave: (String) -> Unit,
    onGeminiRemove: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { ScreenTitle("App integrations") }
        item { GeminiCard(geminiConnected, geminiMessage, onGeminiSave, onGeminiRemove, onTest) }
        item { ClaudeCard(connected, smart, message, onSave, onDisconnect, onTest) }
        items(integrations) { (name, status) -> InfoCard(name, status) }
    }
}

@Composable
private fun ClaudeCard(
    connected: Boolean,
    smart: Boolean,
    message: String,
    onSave: (String, String, Boolean) -> Unit,
    onDisconnect: () -> Unit,
    onTest: () -> Unit
) {
    var url by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var useSmart by remember(smart) { mutableStateOf(smart) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Claude AI", fontSize = 16.sp)
            Text(
                if (connected) "Connected. JARVIS can answer questions and understand English, Hindi and Hinglish."
                else "Not connected. Only simple offline commands work. See docs/SETUP.md in your GitHub repository.",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = url, onValueChange = { url = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text(if (connected) "Proxy address (saved)" else "Proxy address (https://...)") }
            )
            OutlinedTextField(
                value = token, onValueChange = { token = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                visualTransformation = PasswordVisualTransformation(),
                label = { Text(if (connected) "Access token (saved)" else "Access token") }
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Smarter mode", fontSize = 14.sp)
                    Text("Uses Claude Sonnet: better answers, slower and about 20 times the cost.", fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = useSmart, onCheckedChange = { useSmart = it })
            }
            OutlinedButton(
                onClick = { onSave(url, token, useSmart); token = "" },
                enabled = (url.isNotBlank() && token.isNotBlank()) || (connected && url.isBlank() && token.isBlank()),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Save") }
            if (connected) {
                OutlinedButton(onClick = onTest, modifier = Modifier.fillMaxWidth()) { Text("Test connection") }
                OutlinedButton(onClick = onDisconnect, modifier = Modifier.fillMaxWidth()) { Text("Disconnect and delete settings") }
            }
            if (message.isNotEmpty()) Text(message, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun GeminiCard(
    connected: Boolean,
    message: String,
    onSave: (String) -> Unit,
    onRemove: () -> Unit,
    onTest: () -> Unit
) {
    var key by remember { mutableStateOf("") }
    val prefs = Prefs(LocalContext.current)
    var human by remember { mutableStateOf(prefs.humanVoice) }
    var voice by remember { mutableStateOf(prefs.voiceName) }
    var voiceResult by remember { mutableStateOf("") }
    val context = LocalContext.current
    val speaker = remember { Speaker(context) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { speaker.release() } }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Google Gemini (free)", fontSize = 16.sp)
            Text(
                if (connected) "Connected. JARVIS can answer any question, search the web and control the phone. (If Claude is also connected, Claude is used.)"
                else "Free. Get a key at aistudio.google.com, tap Get API key, then paste it here. No card needed. The free tier has daily limits, and Google may use free-tier chats to improve its products.",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = key, onValueChange = { key = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                visualTransformation = PasswordVisualTransformation(),
                label = { Text(if (connected) "Google key (saved)" else "Google AI key") }
            )
            OutlinedButton(
                onClick = { onSave(key); key = "" }, enabled = key.isNotBlank(), modifier = Modifier.fillMaxWidth()
            ) { Text("Save key") }
            if (connected) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Human voice", fontSize = 14.sp)
                        Text("Natural voice from Gemini. If it is not available, the phone voice is used.", fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = human, onCheckedChange = { human = it; prefs.humanVoice = it })
                }
                if (human) OutlinedButton(
                    onClick = { voice = if (voice == "Charon") "Kore" else "Charon"; prefs.voiceName = voice },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (voice == "Charon") "Voice: male (tap for female)" else "Voice: female (tap for male)") }
                if (human) {
                    OutlinedButton(
                        onClick = {
                            voiceResult = "Testing..."
                            Speaker.resetPause()
                            speaker.speak("Yes sir. This is my natural voice.")
                            scope.launch {
                                delay(9000)
                                voiceResult = if (Speaker.lastIssue.isEmpty()) "Natural voice worked. If you heard the phone voice instead, tell me."
                                    else "Natural voice failed, using the phone voice. Reason: " + Speaker.lastIssue
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Test human voice") }
                    if (voiceResult.isNotEmpty()) Text(voiceResult, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                }
                OutlinedButton(onClick = onTest, modifier = Modifier.fillMaxWidth()) { Text("Test connection") }
                OutlinedButton(onClick = onRemove, modifier = Modifier.fillMaxWidth()) { Text("Remove key") }
            }
            if (message.isNotEmpty()) Text(message, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
        }
    }
}

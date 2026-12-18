package com.jarvis.ai.ui

import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.LaunchedEffect
import com.jarvis.ai.data.Prefs
import com.jarvis.ai.voice.VoiceLock
import com.jarvis.ai.voice.WakeKeywords
import com.jarvis.ai.voice.WakeService
import com.jarvis.ai.voice.WakeStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import com.jarvis.ai.brain.Command
import com.jarvis.ai.tools.PhoneTools
import com.jarvis.ai.tools.CommsTools
import com.jarvis.ai.tools.Contact
import com.jarvis.ai.tools.Contacts
import com.jarvis.ai.brain.Media
import com.jarvis.ai.Confirm
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.jarvis.ai.voice.VoiceController
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jarvis.ai.JarvisViewModel

private enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Filled.Home),
    CHAT("Chat", Icons.Filled.Email),
    HISTORY("History", Icons.AutoMirrored.Filled.List),
    PRIVACY("Privacy", Icons.Filled.Lock),
    APPS("Apps", Icons.Filled.Settings)
}

/** The bottom bar and the screen above it. */
@Composable
fun JarvisApp(model: JarvisViewModel = viewModel()) {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }

    val context = LocalContext.current
    val askNotifications = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    fun granted(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    val askContacts = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    // The system photo picker: JARVIS only gets the one file you choose.
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { file ->
        val result = if (file == null) "Kuch share nahi kiya."
        else CommsTools.share(context, file, context.contentResolver.getType(file) ?: "*/*")
        model.report("Share file", result)
    }

    var waitingCall by remember { mutableStateOf<Contact?>(null) }
    val askCall = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { allowed ->
        waitingCall?.let { model.report("Call ${it.name}", CommsTools.call(context, it, allowed)) }
        waitingCall = null
    }

    fun prepare(name: String, message: String?): String {
        if (!granted(Manifest.permission.READ_CONTACTS)) {
            askContacts.launch(Manifest.permission.READ_CONTACTS)
            return "Abhi kuch nahi kiya. Contacts permission Allow karo, phir command dobara bolo."
        }
        val found = Contacts.find(context, name)
        if (found.isEmpty()) return "\"$name\" contacts mein nahi mila. Wahi naam bolo jo save hai."
        model.confirm = Confirm(found, message)
        return "Screen par naam check karke tap karo."
    }

    fun run(command: Command): String {
        model.confirm = null
        when (command) {
            is Command.Call -> return prepare(command.name, null)
            is Command.WhatsApp -> return prepare(command.name, command.message)
            is Command.Dial -> return CommsTools.dial(context, command.number)
            is Command.Share -> {
                val type = when (command.kind) {
                    Media.PHOTO -> ActivityResultContracts.PickVisualMedia.ImageOnly
                    Media.VIDEO -> ActivityResultContracts.PickVisualMedia.VideoOnly
                    Media.ANY -> ActivityResultContracts.PickVisualMedia.ImageAndVideo
                }
                picker.launch(PickVisualMediaRequest(type))
                return "File chuno."
            }
            else -> Unit
        }
        // Reminders need notification permission on Android 13 and newer.
        if (command is Command.Reminder && Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            return "Reminder abhi set NAHI hua. Notification Allow karo, phir command dobara bhejo. " +
                "Popup na aaye to phone Settings > Apps > JARVIS AI > Notifications on karo."
        }
        return PhoneTools(context).run(command)
    }

    val voice = remember {
        lateinit var controller: VoiceController
        controller = VoiceController(
            context = context,
            onListening = { model.listening = it },
            onLevel = { model.level = it },
            onText = { heard ->
                val reply = model.send(heard, ::run)
                model.status = "Aap: $heard\n\n$reply"
                controller.speak(reply)
            },
            onProblem = { model.status = it }
        )
        controller
    }
    DisposableEffect(Unit) { onDispose { voice.release() } }
    // Never keep the microphone on after leaving the app.
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        if (model.listening) voice.stop()
    }

    val askMicrophone = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) voice.listen()
        else model.status = "Mic permission ke bina sun nahi sakta. Chat mein type kar sakte ho."
    }

    fun onMicClick() {
        // The microphone can serve only one listener, so hands-free mode steps aside.
        if (WakeStatus.running) WakeService.stop(context)
        if (model.listening) {
            voice.stop()
        } else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            voice.listen()
        } else {
            askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // Hands-free ("Hey Jarvis") settings.
    val prefs = remember { Prefs(context) }
    val voiceLock = remember { VoiceLock(context) }
    DisposableEffect(Unit) { onDispose { voiceLock.release() } }
    var phrase by remember { mutableStateOf(prefs.wakePhrase) }
    var enrolled by remember { mutableStateOf(voiceLock.enrolled()) }
    var lockOn by remember { mutableStateOf(prefs.voiceLock) }
    var enrolMessage by remember { mutableStateOf("") }
    var enrolNow by remember { mutableStateOf(false) }

    fun startWake() {
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        WakeService.start(context)
    }
    val askMicForWake = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { ok ->
        if (ok) startWake() else WakeStatus.message = "Mic permission ke bina hands-free nahi chalega."
    }
    val askMicForEnrol = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { ok -> if (ok) enrolNow = true else enrolMessage = "Mic permission chahiye." }

    LaunchedEffect(enrolNow) {
        if (!enrolNow) return@LaunchedEffect
        val clips = mutableListOf<FloatArray>()
        for (i in 1..3) {
            enrolMessage = "Bolo \"${prefs.wakePhrase}\" ($i/3). 3 second record hoga..."
            delay(900)
            val clip = withContext(Dispatchers.IO) { VoiceLock.record(3) }
            if (clip == null) {
                enrolMessage = "Mic nahi khul paya."
                enrolNow = false
                return@LaunchedEffect
            }
            clips.add(clip)
        }
        enrolMessage = "Awaaz process ho rahi hai..."
        enrolMessage = try {
            withContext(Dispatchers.IO) { voiceLock.enrol(clips) }
            enrolled = true
            "Awaaz register ho gayi. Ab \"Sirf meri awaaz\" on karke test karo."
        } catch (e: Throwable) {
            "Awaaz register nahi ho paayi."
        }
        enrolNow = false
    }

    val pendingCommand = WakeStatus.pendingCommand
    LaunchedEffect(pendingCommand) {
        if (pendingCommand != null) {
            WakeStatus.pendingCommand = null
            tab = Tab.HOME
            val reply = model.send(pendingCommand, ::run)
            model.status = "Aap: $pendingCommand\n\n$reply"
        }
    }

    fun open(next: Tab) {
        voice.stop()
        tab = next
    }

    // The phone's Back button returns to Home first.
    BackHandler(enabled = tab != Tab.HOME) { open(Tab.HOME) }

    model.confirm?.let { pending ->
        ConfirmDialog(
            confirm = pending,
            onChoose = { contact ->
                model.confirm = null
                val message = pending.message
                if (message != null) {
                    model.report("WhatsApp ${contact.name}", CommsTools.whatsApp(context, contact, message))
                } else if (granted(Manifest.permission.CALL_PHONE)) {
                    model.report("Call ${contact.name}", CommsTools.call(context, contact, true))
                } else {
                    waitingCall = contact
                    askCall.launch(Manifest.permission.CALL_PHONE)
                }
            },
            onCancel = {
                model.confirm = null
                model.report("Cancel", "Cancel kar diya. Kuch nahi hua.")
            }
        )
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { item ->
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { open(item) },
                        icon = { Icon(item.icon, contentDescription = null) },
                        label = { Text(item.label) }
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            when (tab) {
                Tab.HOME -> HomeScreen(model.listening, model.level, model.status, ::onMicClick) {
                    WakeCard(
                        running = WakeStatus.running,
                        message = WakeStatus.message,
                        phrase = phrase,
                        enrolled = enrolled,
                        voiceLock = lockOn,
                        enrolMessage = enrolMessage,
                        onRunning = { on ->
                            if (!on) WakeService.stop(context)
                            else if (granted(Manifest.permission.RECORD_AUDIO)) startWake()
                            else askMicForWake.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        onSavePhrase = { text ->
                            val clean = text.trim().lowercase()
                            val vocab = context.assets.open("kws/tokens.txt").bufferedReader()
                                .useLines { lines -> lines.map { it.substringBefore(' ') }.toSet() }
                            if (WakeKeywords.line(clean, vocab) == null) {
                                enrolMessage = "Ye wake word nahi ban sakta. 1 se 4 English shabd use karo."
                            } else {
                                prefs.wakePhrase = clean
                                phrase = clean
                                enrolMessage = "Save ho gaya. Hands-free band karke dobara on karo, aur awaaz dobara register karo."
                            }
                        },
                        onEnrol = {
                            when {
                                WakeStatus.running -> enrolMessage = "Pehle Hands-free band karo."
                                granted(Manifest.permission.RECORD_AUDIO) -> enrolNow = true
                                else -> askMicForEnrol.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        onDeleteVoice = {
                            voiceLock.delete()
                            enrolled = false
                            lockOn = false
                            prefs.voiceLock = false
                            enrolMessage = "Awaaz ka data delete ho gaya."
                        },
                        onVoiceLock = { lockOn = it; prefs.voiceLock = it },
                        onBatterySettings = {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
                            )
                        }
                    )
                }
                Tab.CHAT -> ChatScreen(model.messages) { text -> model.send(text, ::run) }
                Tab.HISTORY -> HistoryScreen(model.history)
                Tab.PRIVACY -> PrivacyScreen(model::clearAll)
                Tab.APPS -> AppsScreen()
            }
        }
    }
}

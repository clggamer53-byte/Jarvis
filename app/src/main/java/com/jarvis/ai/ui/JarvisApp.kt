package com.jarvis.ai.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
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
                Tab.HOME -> HomeScreen(model.listening, model.level, model.status, ::onMicClick)
                Tab.CHAT -> ChatScreen(model.messages) { text -> model.send(text, ::run) }
                Tab.HISTORY -> HistoryScreen(model.history)
                Tab.PRIVACY -> PrivacyScreen(model::clearAll)
                Tab.APPS -> AppsScreen()
            }
        }
    }
}

package com.jarvis.ai.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import com.jarvis.ai.brain.Command
import com.jarvis.ai.tools.PhoneTools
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

    fun run(command: Command): String {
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

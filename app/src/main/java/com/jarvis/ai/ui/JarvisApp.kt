package com.jarvis.ai.ui

import android.Manifest
import android.content.pm.PackageManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.fragment.app.FragmentActivity
import androidx.compose.runtime.rememberCoroutineScope
import com.jarvis.ai.brain.Assistant
import com.jarvis.ai.data.MemoryStore
import com.jarvis.ai.data.GeminiConfig
import com.jarvis.ai.data.ProxyConfig
import kotlinx.coroutines.launch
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
import androidx.compose.material.icons.filled.Star
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.unit.dp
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
import com.jarvis.ai.ChatMessage

private enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Filled.Home),
    CHAT("Chat", Icons.Filled.Email),
    HISTORY("History", Icons.AutoMirrored.Filled.List),
    PRIVACY("Privacy", Icons.Filled.Lock),
    SETTINGS("Settings", Icons.Filled.Settings),
    APPS("Apps", Icons.Filled.Star)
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
    var sharingToYouTube by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { file ->
        val type = file?.let { context.contentResolver.getType(it) } ?: "*/*"
        val result = when {
            file == null -> "Nothing was shared."
            sharingToYouTube -> CommsTools.shareToYouTube(context, file, type)
            else -> CommsTools.share(context, file, type)
        }
        model.report(if (sharingToYouTube) "Share to YouTube" else "Share file", result)
        sharingToYouTube = false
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
            return "I did nothing yet. Allow the Contacts permission, then ask again."
        }
        val found = Contacts.find(context, name)
        if (found.isEmpty()) return "I could not find \"$name\" in your contacts. Use the name exactly as saved."
        model.confirm = Confirm(found, message)
        return "Please check the name on screen and tap it."
    }

    fun run(command: Command): String {
        model.confirm = null
        when (command) {
            is Command.Call -> return prepare(command.name, null)
            is Command.WhatsApp -> return prepare(command.name, command.message)
            is Command.Dial -> return CommsTools.dial(context, command.number)
            is Command.YouTube -> {
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                clipboard.setPrimaryClip(
                    ClipData.newPlainText("YouTube", command.title + "\n\n" + command.description)
                )
                sharingToYouTube = true
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                return "Title and description are copied. Choose the video: YouTube opens and you paste them and publish it yourself."
            }
            is Command.Share -> {
                val type = when (command.kind) {
                    Media.PHOTO -> ActivityResultContracts.PickVisualMedia.ImageOnly
                    Media.VIDEO -> ActivityResultContracts.PickVisualMedia.VideoOnly
                    Media.ANY -> ActivityResultContracts.PickVisualMedia.ImageAndVideo
                }
                picker.launch(PickVisualMediaRequest(type))
                return "Please choose a file."
            }
            else -> Unit
        }
        // Reminders need notification permission on Android 13 and newer.
        if (command is Command.Reminder && Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            return "The reminder was NOT set yet. Allow notifications, then ask again. If no popup appears, turn on Notifications in phone Settings > Apps > JARVIS AI."
        }
        return PhoneTools(context).run(command)
    }

    val voice = remember {
        VoiceController(
            context = context,
            onListening = { model.listening = it },
            onLevel = { model.level = it },
            onText = { heard -> model.voiceInput = heard },
            onProblem = { model.status = it }
        )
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
        else model.status = "I cannot listen without the microphone permission. You can type in Chat."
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
    var speechLang by remember { mutableStateOf(prefs.speechLanguage) }
    var enrolMessage by remember { mutableStateOf("") }
    var enrolNow by remember { mutableStateOf(false) }

    val askPhone = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    fun startWake() {
        // Phone permissions let JARVIS call for you and tell you who is calling. Asked only for what is missing.
        val phone = listOf(
            Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CALL_LOG,
            Manifest.permission.ANSWER_PHONE_CALLS, Manifest.permission.CALL_PHONE, Manifest.permission.READ_CONTACTS,
            Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR, Manifest.permission.SEND_SMS
        ).filter { !granted(it) }
        if (phone.isNotEmpty()) askPhone.launch(phone.toTypedArray())
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        WakeService.start(context)
    }
    val askMicForWake = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { ok ->
        if (ok) startWake() else WakeStatus.message = "Hands-free needs the microphone permission."
    }
    val askMicForEnrol = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { ok -> if (ok) enrolNow = true else enrolMessage = "Microphone permission is needed." }

    LaunchedEffect(enrolNow) {
        if (!enrolNow) return@LaunchedEffect
        val clips = mutableListOf<FloatArray>()
        for (i in 1..3) {
            enrolMessage = "Say \"${prefs.wakePhrase}\" ($i/3). Recording 3 seconds..."
            delay(900)
            val clip = withContext(Dispatchers.IO) { VoiceLock.record(3) }
            if (clip == null) {
                enrolMessage = "Could not open the microphone."
                enrolNow = false
                return@LaunchedEffect
            }
            clips.add(clip)
        }
        enrolMessage = "Processing your voice..."
        enrolMessage = try {
            withContext(Dispatchers.IO) { voiceLock.enrol(clips) }
            enrolled = true
            "Voice registered. Now turn on \"Wake only for my voice\" and test it."
        } catch (e: Throwable) {
            "Could not register your voice."
        }
        enrolNow = false
    }

    // Claude (through your proxy), memory, and the offline fallback.
    val assistant = remember { Assistant(context) }
    val proxy = remember { ProxyConfig(context) }
    val memory = remember { MemoryStore(context) }
    val scope = rememberCoroutineScope()
    var connected by remember { mutableStateOf(proxy.load() != null) }
    var smart by remember { mutableStateOf(proxy.load()?.smart ?: false) }
    var proxyMessage by remember { mutableStateOf("") }
    val geminiStore = remember { GeminiConfig(context) }
    var geminiConnected by remember { mutableStateOf(geminiStore.key() != null) }
    var geminiMessage by remember { mutableStateOf("") }
    var facts by remember { mutableStateOf(memory.all()) }
    var lockMessage by remember { mutableStateOf("") }
    var appLock by remember { mutableStateOf(prefs.appLock) }

    fun submit(text: String, speak: Boolean) {
        val clean = text.trim()
        if (clean.isEmpty() || model.thinking) return
        model.addUserMessage(clean)
        model.thinking = true
        model.status = "Thinking..."
        scope.launch {
            val reply = assistant.respond(clean) { command -> run(command) }
            model.thinking = false
            model.addReply(clean, reply)
            model.status = "You: $clean\n\n$reply"
            facts = memory.all()
            if (speak) voice.speak(reply)
        }
    }

    // Chat history is kept encrypted on the phone, and cleared with "Delete everything".
    val chatFile = remember { com.jarvis.ai.data.SecureFile(context, "chat.bin") }
    LaunchedEffect(Unit) {
        try {
            val saved = org.json.JSONArray(String(chatFile.read() ?: return@LaunchedEffect))
            if (saved.length() > 0 && model.messages.size <= 1) {
                model.messages.clear()
                for (i in 0 until saved.length()) {
                    val o = saved.getJSONObject(i)
                    model.messages.add(ChatMessage(o.getString("t"), o.getBoolean("u")))
                }
            }
        } catch (e: Exception) { /* start fresh */ }
    }
    LaunchedEffect(model.messages.size) {
        val array = org.json.JSONArray()
        model.messages.takeLast(100).forEach { array.put(org.json.JSONObject().put("t", it.text).put("u", it.fromUser)) }
        chatFile.write(array.toString().toByteArray())
    }

    var photoQuestion by remember { mutableStateOf("") }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && !model.thinking) {
            val q = photoQuestion
            model.addUserMessage("[Photo] " + q.ifBlank { "What is in this photo?" })
            model.thinking = true
            scope.launch {
                val jpeg = withContext(kotlinx.coroutines.Dispatchers.IO) {
                    try {
                        val source = android.graphics.ImageDecoder.createSource(context.contentResolver, uri)
                        val bitmap = android.graphics.ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                            val scale = 1280f / maxOf(info.size.width, info.size.height)
                            if (scale < 1f) decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
                            decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                        }
                        java.io.ByteArrayOutputStream().also { bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, it) }.toByteArray()
                    } catch (e: Exception) { null }
                }
                val reply = if (jpeg == null) "I could not open that photo." else assistant.askPhoto(jpeg, q)
                model.thinking = false
                model.addReply("[Photo]", reply)
            }
        }
    }

    val heard = model.voiceInput
    LaunchedEffect(heard) {
        if (heard != null) {
            model.voiceInput = null
            submit(heard, true)
        }
    }

    val pendingCommand = WakeStatus.pendingCommand
    LaunchedEffect(pendingCommand) {
        if (pendingCommand != null) {
            WakeStatus.pendingCommand = null
            tab = Tab.HOME
            submit(pendingCommand, false)
        }
    }

    fun open(next: Tab) {
        voice.stop()
        facts = memory.all()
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
                model.report("Cancel", "Cancelled. Nothing was done.")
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
                Tab.SETTINGS -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ScreenTitle("Settings")
                    WakeCard(
                        running = WakeStatus.running,
                        message = WakeStatus.message,
                        phrase = phrase,
                        enrolled = enrolled,
                        voiceLock = lockOn,
                        enrolMessage = enrolMessage,
                        onRunning = { on ->
                            if (!on) WakeService.stop(context)
                            else if (!Settings.canDrawOverlays(context) && !prefs.overlayAsked) {
                                // Needed so apps open by themselves after "Hey Jarvis". Shown once.
                                prefs.overlayAsked = true
                                context.startActivity(
                                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName))
                                )
                            } else if (granted(Manifest.permission.RECORD_AUDIO)) startWake()
                            else askMicForWake.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        onSavePhrase = { text ->
                            val clean = text.trim().lowercase()
                            val vocab = context.assets.open("kws/tokens.txt").bufferedReader()
                                .useLines { lines -> lines.map { it.substringBefore(' ') }.toSet() }
                            if (WakeKeywords.line(clean, vocab) == null) {
                                enrolMessage = "That wake word is not possible. Use 1 to 4 English words."
                            } else {
                                prefs.wakePhrase = clean
                                phrase = clean
                                enrolMessage = "Saved. Turn hands-free off and on again, and register your voice again."
                            }
                        },
                        onEnrol = {
                            when {
                                WakeStatus.running -> enrolMessage = "Turn hands-free off first."
                                granted(Manifest.permission.RECORD_AUDIO) -> enrolNow = true
                                else -> askMicForEnrol.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        onDeleteVoice = {
                            voiceLock.delete()
                            enrolled = false
                            lockOn = false
                            prefs.voiceLock = false
                            enrolMessage = "Voice data deleted."
                        },
                        onVoiceLock = { lockOn = it; prefs.voiceLock = it },
                        speechLanguage = speechLang,
                        onSpeechLanguage = { prefs.speechLanguage = it; speechLang = it },
                        onBatterySettings = {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
                            )
                        }
                    )
                    var friend by remember { mutableStateOf(prefs.friendMode) }
                    FriendCard(friend) { friend = it; prefs.friendMode = it }
                    var briefHour by remember { mutableStateOf(prefs.briefHour) }
                    BriefCard(briefHour) {
                        briefHour = it
                        prefs.briefHour = it
                        com.jarvis.ai.tools.BriefWorker.schedule(context)
                    }
                    if (!com.jarvis.ai.BuildConfig.LITE) NotificationCard(com.jarvis.ai.tools.JarvisNotifications.enabled(context)) {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    }
                    LocationCard {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
                        )
                    }
                    if (!com.jarvis.ai.BuildConfig.LITE) AccessCard(com.jarvis.ai.tools.JarvisAccess.enabled(context)) {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                    OverlayCard(Settings.canDrawOverlays(context)) {
                        context.startActivity(
                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName))
                        )
                    }
                }
                Tab.CHAT -> ChatScreen(model.messages, model.thinking, onPhoto = { q -> photoQuestion = q; pickPhoto.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { text -> submit(text, false) }
                Tab.HISTORY -> HistoryScreen(model.history)
                Tab.PRIVACY -> PrivacyScreen(
                    appLock = appLock,
                    lockMessage = lockMessage,
                    memory = facts,
                    onAppLock = { on ->
                        val activity = context as FragmentActivity
                        if (!on) {
                            prefs.appLock = false; appLock = false; lockMessage = "App lock is off."
                        } else if (!canAuthenticate(context)) {
                            lockMessage = "Set up a fingerprint, face or screen lock in your phone Settings first."
                        } else {
                            authenticate(
                                activity,
                                onSuccess = { prefs.appLock = true; appLock = true; lockMessage = "App lock is on." },
                                onFailure = { lockMessage = it }
                            )
                        }
                    },
                    onDeleteMemory = { memory.remove(it); facts = memory.all() },
                    onClearMemory = { memory.clear(); facts = memory.all() },
                    onDeleteAll = model::clearAll
                )
                Tab.APPS -> AppsScreen(
                    connected = connected,
                    smart = smart,
                    message = proxyMessage,
                    onSave = { url, token, wantSmart ->
                        val address = url.ifBlank { proxy.load()?.url.orEmpty() }
                        val error = proxy.save(address, token, wantSmart)
                        proxyMessage = error ?: "Saved. Tap Test connection."
                        connected = proxy.load() != null
                        smart = wantSmart
                    },
                    onDisconnect = {
                        proxy.clear(); connected = false; smart = false
                        proxyMessage = "Disconnected. Saved settings deleted."
                    },
                    onTest = {
                        tab = Tab.CHAT
                        submit("Hello! Please introduce yourself in one short sentence.", false)
                    },
                    geminiConnected = geminiConnected,
                    geminiMessage = geminiMessage,
                    onGeminiSave = {
                        val error = geminiStore.save(it)
                        geminiMessage = error ?: "Saved. Tap Test connection."
                        geminiConnected = geminiStore.key() != null
                    },
                    onGeminiRemove = {
                        geminiStore.clear(); geminiConnected = false
                        geminiMessage = "Key deleted from this phone."
                    }
                )
            }
        }
    }
}

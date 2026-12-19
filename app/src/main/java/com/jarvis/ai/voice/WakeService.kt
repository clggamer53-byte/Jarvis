package com.jarvis.ai.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.jarvis.ai.MainActivity
import com.jarvis.ai.R
import com.jarvis.ai.brain.Command
import com.jarvis.ai.brain.CommandParser
import com.jarvis.ai.data.Prefs
import com.jarvis.ai.tools.PhoneTools
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.util.Locale
import android.os.VibrationEffect
import android.os.Vibrator
import com.jarvis.ai.brain.Assistant
import com.jarvis.ai.tools.Contacts as Tools
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Listens for the wake word while the app is closed. A notification is always visible.
 * Audio is analysed in memory and never saved. Wake word detection works on the phone.
 */
class WakeService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var worker: Thread? = null
    @Volatile private var alive = false

    /** After "Hey Jarvis" the conversation stays open until the user says stop. */
    private var conversation = false
    private var silent = 0

    // Incoming calls: announce who is calling, then listen once for answer / reject.
    private var callMode = false
    private var callPending: String? = null
    private var ringing = false
    private var announced = false
    private var ringNumber: String? = null
    private val ringReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val state = intent?.getStringExtra(android.telephony.TelephonyManager.EXTRA_STATE) ?: return
            if (state == android.telephony.TelephonyManager.EXTRA_STATE_RINGING) {
                val number = intent.getStringExtra(android.telephony.TelephonyManager.EXTRA_INCOMING_NUMBER)
                if (number != null) ringNumber = number
                if (!ringing) {
                    ringing = true
                    announced = false
                    // The number can arrive a moment later, so wait a little before announcing.
                    main.postDelayed({ announceRing() }, if (number != null) 0L else 1500L)
                } else if (number != null && !announced) {
                    main.post { announceRing() }
                }
            } else {
                ringing = false
                announced = false
                ringNumber = null
                if (callMode) {
                    callMode = false
                    destroyRecognizer()
                    speaker?.stop()
                    resume(null)
                }
            }
        }
    }

    private fun announceRing() {
        if (!alive || !ringing || announced) return
        announced = true
        val number = ringNumber
        val name = if (number != null) Tools.nameFor(this, number) ?: number.filter { it.isDigit() || it == '+' }.let { digits ->
            digits.toList().joinToString(" ")
        } else "an unknown number"
        callPending = name
        // Stop the wake-word microphone so the recognizer can use it.
        if (capturing) {
            capturing = false
        } else {
            destroyRecognizer()
            speaker?.stop()
            startCallPrompt()
        }
    }

    private fun startCallPrompt() {
        val name = callPending ?: return
        callPending = null
        callMode = true
        WakeStatus.message = "Incoming call from $name"
        val voice = speaker
        val line = "Call from $name. Say answer, or reject."
        if (voice == null) listenForCommand() else voice.speak(line) { if (callMode) listenForCommand() }
    }
    @Volatile private var capturing = false
    private var spotter: KeywordSpotter? = null
    private var lock: VoiceLock? = null
    private var recognizer: SpeechRecognizer? = null
    private var speaker: Speaker? = null
    private var tapId = 100
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val assistant by lazy { Assistant(this) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (alive) return START_NOT_STICKY
        try {
            startForeground(1, listeningNotification("Listening for your wake word"),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (e: Exception) {
            WakeStatus.message = "Background microphone could not start. Open the app and turn it on again."
            stopSelf()
            return START_NOT_STICKY
        }
        alive = true
        WakeStatus.running = true
        WakeStatus.message = "Say \"${Prefs(this).wakePhrase}\""
        speaker = Speaker(this).also { it.prefetch(GREETING) }
        try {
            registerReceiver(ringReceiver, android.content.IntentFilter(android.telephony.TelephonyManager.ACTION_PHONE_STATE_CHANGED))
        } catch (e: Exception) {
            // No phone permission yet: calls simply are not announced.
        }
        startCapture()
        return START_NOT_STICKY
    }

    private fun channel(id: String, name: String, importance: Int) {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(id, name, importance))
    }

    private fun listeningNotification(text: String): Notification {
        channel("listening", "Wake word listening", NotificationManager.IMPORTANCE_LOW)
        val stop = PendingIntent.getService(
            this, 0, Intent(this, WakeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, "listening")
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("JARVIS microphone is on")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Turn off", stop).build())
            .build()
    }

    private fun startCapture() {
        if (!alive || capturing) return
        capturing = true
        worker = Thread { listenLoop() }.apply { start() }
    }

    /** Reads the microphone in small pieces and looks for the wake word. */
    private fun listenLoop() {
        val rate = VoiceLock.SAMPLE_RATE
        val prefs = Prefs(this)
        val vocab = assets.open("kws/tokens.txt").bufferedReader().useLines { lines ->
            lines.map { it.substringBefore(' ') }.toSet()
        }
        val keywords = WakeKeywords.all(prefs.wakePhrase, vocab)
        if (keywords == null) {
            fail("The wake phrase has letters the model does not know. Use English letters.")
            return
        }
        val engine = try {
            spotter ?: KeywordSpotter(assets, KeywordSpotterConfig(
                featConfig = FeatureConfig(sampleRate = rate, featureDim = 80),
                modelConfig = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(
                        encoder = "kws/encoder.onnx", decoder = "kws/decoder.onnx", joiner = "kws/joiner.onnx"
                    ),
                    tokens = "kws/tokens.txt", modelType = "zipformer2", numThreads = 2
                ),
                keywordsFile = "kws/keywords.txt",
                keywordsScore = 3.0f,
                keywordsThreshold = 0.1f
            )).also { spotter = it }
        } catch (e: Throwable) {
            fail("The wake word model could not load.")
            return
        }
        val useLock = prefs.voiceLock
        if (useLock && lock == null) lock = VoiceLock(this)
        val minimum = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, rate)
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            fail("Could not open the microphone. Another app may be using it.")
            return
        }
        val stream = engine.createStream(keywords)
        val ring = FloatArray(rate * 2)
        var write = 0
        val raw = ShortArray(1600)
        var woke: FloatArray? = null
        var chunks = 0
        var peak = 0f
        try {
            recorder.startRecording()
            while (capturing) {
                val n = recorder.read(raw, 0, raw.size)
                if (n < 0) break
                if (n == 0) continue
                val chunk = FloatArray(n) { raw[it] / 32768f }
                for (v in chunk) {
                    ring[write] = v; write = (write + 1) % ring.size
                    if (kotlin.math.abs(v) > peak) peak = kotlin.math.abs(v)
                }
                // Shows on the Home card twice a second, so you can see the mic hears you.
                if (++chunks % 5 == 0) {
                    val shown = (peak * 100).toInt()
                    peak = 0f
                    main.post { if (alive) WakeStatus.message = "Voice level: $shown%. Say: ${prefs.wakePhrase}" }
                }
                stream.acceptWaveform(chunk, rate)
                while (engine.isReady(stream)) engine.decode(stream)
                if (engine.getResult(stream).keyword.isNotEmpty()) {
                    engine.reset(stream)
                    main.post { WakeStatus.message = "Wake word heard!" }
                    val clip = ring.copyOfRange(write, ring.size) + ring.copyOfRange(0, write)
                    if (useLock && lock?.enrolled() == true && lock?.matches(clip) != true) {
                        main.post { WakeStatus.message = "Heard the wake word, but the voice did not match. Did nothing." }
                        continue
                    }
                    woke = clip
                    break
                }
            }
        } catch (e: Throwable) {
            fail("A listening problem happened.")
        } finally {
            try { recorder.stop() } catch (_: Exception) {}
            recorder.release()
            stream.release()
        }
        capturing = false
        if (woke != null) main.post { beepThenListen() }
        else if (callPending != null) main.post { startCallPrompt() }
        else if (alive) main.post { stopSelf() }
    }

    private fun fail(message: String) {
        capturing = false
        main.post {
            WakeStatus.message = message
            stopSelf()
        }
    }

    /** A short buzz instead of a beep: instant, silent, and not picked up by the microphone. */
    private fun beepThenListen() {
        if (!alive) return
        getSystemService(Vibrator::class.java)
            ?.vibrate(VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE))
        conversation = true
        silent = 0
        val voice = speaker
        // Say "Yes sir" first, and only start listening once it has finished so JARVIS does not hear itself.
        if (voice == null) listenForCommand() else voice.speak(GREETING) { listenForCommand() }
    }

    private fun listenForCommand() {
        if (!alive) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            conversation = false
            resume("No speech service found.")
            return
        }
        WakeStatus.message = "Listening..."
        val session = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer = session
        session.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                if (session != recognizer) return
                val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                destroyRecognizer()
                if (heard.isNullOrBlank()) quiet("I did not hear anything.") else { silent = 0; handle(heard) }
            }

            override fun onError(error: Int) {
                if (session != recognizer) return
                destroyRecognizer()
                if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) conversation = false
                quiet("I did not catch that.")
            }

            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        session.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Prefs(this).speechLanguage)
        )
    }

    private fun destroyRecognizer() {
        recognizer?.destroy()
        recognizer = null
    }

    /** Android blocks apps from opening screens on their own, so those steps become a notification tap. */
    private fun handle(heard: String) {
        if (callMode) {
            callMode = false
            val t = heard.lowercase()
            val tools = com.jarvis.ai.tools.DeviceTools(this)
            val reply = when {
                Regex("answer|pick|uthao|utha|receive|haan|yes|हाँ|उठा").containsMatchIn(t) -> tools.answerCall()
                Regex("reject|cut|decline|end|kaat|katt|band|no\\b|nahi|काट|नहीं").containsMatchIn(t) -> tools.endCall()
                else -> "I left the call ringing."
            }
            WakeStatus.message = "You: $heard\n$reply"
            say(reply)
            return
        }
        if (isStop(heard)) {
            conversation = false
            WakeStatus.message = "You: $heard\nConversation ended."
            say("Okay sir. Say Hey Jarvis whenever you need me.")
            return
        }
        WakeStatus.message = "Thinking..."
        scope.launch {
            val reply = assistant.respond(heard) { command ->
                val needsScreen = command is Command.Call || command is Command.Dial ||
                    command is Command.WhatsApp || command is Command.Share || command is Command.YouTube
                if (needsScreen) {
                    tapNotification(heard, Intent(this@WakeService, MainActivity::class.java).putExtra(EXTRA_COMMAND, heard))
                    "Prepared. The user must tap the notification to confirm and finish."
                } else {
                    var tapped = false
                    val canOpen = Settings.canDrawOverlays(this@WakeService)
                    val result = PhoneTools(this@WakeService) { intent ->
                        if (canOpen) {
                            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } else {
                            tapped = true
                            tapNotification(heard, intent)
                        }
                    }.run(command)
                    if (tapped) "Prepared. The user must tap the notification to finish." else result
                }
            }
            WakeStatus.message = "You: $heard\n$reply"
            say(reply)
        }
    }

    private fun tapNotification(title: String, intent: Intent) {
        channel("actions", "JARVIS actions", NotificationManager.IMPORTANCE_HIGH)
        val pending = PendingIntent.getActivity(
            this, tapId, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE
        )
        getSystemService(NotificationManager::class.java).notify(
            tapId++,
            Notification.Builder(this, "actions")
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("Tap to finish")
                .setContentText(title)
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build()
        )
    }

    private fun say(text: String) {
        val voice = speaker
        if (voice == null) {
            resume(null)
            return
        }
        voice.speak(text) { resume(null) }
    }

    private val stopWords = Regex("\\b(stop|ruk|ruko|rukja|bye|bas|exit)\\b|band ho ja|that's all|that is all|रुक|बंद हो|बस")

    /** "Jarvis now stop", "Jarvis ab ruk jao", "stop Jarvis", "ab ruk jao". */
    private fun isStop(heard: String): Boolean {
        val t = heard.lowercase().trim()
        val named = "jarvis" in t || "jarwis" in t || "जार्विस" in t || "जारविस" in t
        if (named && stopWords.containsMatchIn(t) && t.split(" ").size <= 8) return true
        return t == "now stop" || t == "ab ruk jao" || t == "ab ruko" || t == "अब रुक जाओ"
    }

    /** Nothing was said: keep listening, but give up after a while to save the battery. */
    private fun quiet(note: String) {
        if (callMode) { callMode = false; resume(note); return }
        if (!conversation) { resume(note); return }
        silent++
        if (silent >= SILENT_LIMIT) {
            conversation = false
            resume("Conversation ended after a long silence. Say Hey Jarvis to start again.")
        } else {
            main.postDelayed({ if (alive && conversation) listenForCommand() }, 300)
        }
    }

    /** Back to waiting for the wake word. */
    private fun resume(note: String?) {
        if (note != null) WakeStatus.message = note
        if (conversation && alive) {
            listenForCommand()
            return
        }
        if (alive) startCapture()
    }

    override fun onDestroy() {
        alive = false
        capturing = false
        try { unregisterReceiver(ringReceiver) } catch (_: Exception) {}
        scope.cancel()
        destroyRecognizer()
        speaker?.release()
        worker?.join(1500)
        spotter?.release()
        lock?.release()
        WakeStatus.running = false
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.jarvis.ai.STOP"
        const val EXTRA_COMMAND = "command"
        private const val GREETING = "Yes sir"
        private const val SILENT_LIMIT = 8

        fun start(context: Context) =
            context.startForegroundService(Intent(context, WakeService::class.java))

        fun stop(context: Context) = context.stopService(Intent(context, WakeService::class.java))
    }
}

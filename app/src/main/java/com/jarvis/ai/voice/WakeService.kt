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
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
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

/**
 * Listens for the wake word while the app is closed. A notification is always visible.
 * Audio is analysed in memory and never saved. Wake word detection works on the phone.
 */
class WakeService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var worker: Thread? = null
    @Volatile private var alive = false
    @Volatile private var capturing = false
    private var spotter: KeywordSpotter? = null
    private var lock: VoiceLock? = null
    private var recognizer: SpeechRecognizer? = null
    private var speaker: TextToSpeech? = null
    private var speakerReady = false
    private var tapId = 100

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (alive) return START_NOT_STICKY
        try {
            startForeground(1, listeningNotification("Hey Jarvis suna ja raha hai"),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (e: Exception) {
            WakeStatus.message = "Background mic start nahi hua. App kholkar dobara on karo."
            stopSelf()
            return START_NOT_STICKY
        }
        alive = true
        WakeStatus.running = true
        WakeStatus.message = "\"${Prefs(this).wakePhrase}\" bolo"
        speaker = TextToSpeech(this) { ok -> speakerReady = ok == TextToSpeech.SUCCESS }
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
            .setContentTitle("JARVIS mic on hai")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Band karo", stop).build())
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
            fail("Wake phrase mein aise akshar hain jo model nahi samajhta. English letters use karo.")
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
            fail("Wake word model load nahi hua.")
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
            fail("Mic nahi khul paya. Koi aur app mic use kar rahi hogi.")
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
                    main.post { if (alive) WakeStatus.message = "Awaaz level: $shown%. Bolo: ${prefs.wakePhrase}" }
                }
                stream.acceptWaveform(chunk, rate)
                while (engine.isReady(stream)) engine.decode(stream)
                if (engine.getResult(stream).keyword.isNotEmpty()) {
                    engine.reset(stream)
                    main.post { WakeStatus.message = "Wake word mil gaya!" }
                    val clip = ring.copyOfRange(write, ring.size) + ring.copyOfRange(0, write)
                    if (useLock && lock?.enrolled() == true && lock?.matches(clip) != true) {
                        main.post { WakeStatus.message = "Wake word suna, par awaaz match nahi hui. Kuch nahi kiya." }
                        continue
                    }
                    woke = clip
                    break
                }
            }
        } catch (e: Throwable) {
            fail("Listening mein dikkat aayi.")
        } finally {
            try { recorder.stop() } catch (_: Exception) {}
            recorder.release()
            stream.release()
        }
        capturing = false
        if (woke != null) main.post { beepThenListen() }
        else if (alive) main.post { stopSelf() }
    }

    private fun fail(message: String) {
        capturing = false
        main.post {
            WakeStatus.message = message
            stopSelf()
        }
    }

    private fun beepThenListen() {
        if (!alive) return
        ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80).startTone(ToneGenerator.TONE_PROP_BEEP, 150)
        main.postDelayed({ listenForCommand() }, 350)
    }

    private fun listenForCommand() {
        if (!alive) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            resume("Speech service nahi mili.")
            return
        }
        WakeStatus.message = "Boliye..."
        val session = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer = session
        session.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                if (session != recognizer) return
                val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                destroyRecognizer()
                if (heard.isNullOrBlank()) resume("Kuch sunai nahi diya.") else handle(heard)
            }

            override fun onError(error: Int) {
                if (session != recognizer) return
                destroyRecognizer()
                resume("Command samajh nahi aaya.")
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
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
        )
    }

    private fun destroyRecognizer() {
        recognizer?.destroy()
        recognizer = null
    }

    /** Android blocks apps from opening screens on their own, so those steps become a notification tap. */
    private fun handle(heard: String) {
        val command = CommandParser.parse(heard)
        val needsScreen = command is Command.Call || command is Command.Dial ||
            command is Command.WhatsApp || command is Command.Share
        var tapped = false
        val reply = if (needsScreen) {
            tapNotification(heard, Intent(this, MainActivity::class.java).putExtra(EXTRA_COMMAND, heard))
            "Notification par tap karke confirm karo."
        } else {
            val result = PhoneTools(this) { intent ->
                tapped = true
                tapNotification(heard, intent)
            }.run(command)
            if (tapped) "Notification par tap karo." else result
        }
        WakeStatus.message = "Aap: $heard\n$reply"
        say(reply)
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
                .setContentTitle("Tap karke poora karo")
                .setContentText(title)
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build()
        )
    }

    private fun say(text: String) {
        val voice = speaker
        if (voice == null || !speakerReady) {
            resume(null)
            return
        }
        voice.language = Locale("en", "IN")
        voice.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { main.post { resume(null) } }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { main.post { resume(null) } }
        })
        voice.speak(text, TextToSpeech.QUEUE_FLUSH, null, "reply")
    }

    /** Back to waiting for the wake word. */
    private fun resume(note: String?) {
        if (note != null) WakeStatus.message = note
        if (alive) startCapture()
    }

    override fun onDestroy() {
        alive = false
        capturing = false
        destroyRecognizer()
        speaker?.shutdown()
        worker?.join(1500)
        spotter?.release()
        lock?.release()
        WakeStatus.running = false
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.jarvis.ai.STOP"
        const val EXTRA_COMMAND = "command"

        fun start(context: Context) =
            context.startForegroundService(Intent(context, WakeService::class.java))

        fun stop(context: Context) = context.stopService(Intent(context, WakeService::class.java))
    }
}

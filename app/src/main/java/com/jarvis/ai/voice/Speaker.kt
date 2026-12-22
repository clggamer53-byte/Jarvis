package com.jarvis.ai.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import com.jarvis.ai.data.GeminiConfig
import com.jarvis.ai.data.Prefs
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * JARVIS's voice. With a Gemini key it uses Google's natural human-sounding voices;
 * otherwise (or if that fails) it uses the phone's built-in voice. Call from the main thread.
 * Nothing is recorded or saved.
 */
class Speaker(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val keys = GeminiConfig(context)
    private val prefs = Prefs(context)
    private var job: Job? = null
    private var track: AudioTrack? = null
    private var ready = false
    private var engine: TextToSpeech? = TextToSpeech(context) { ready = it == TextToSpeech.SUCCESS }

    /** [onDone] runs on the main thread when speaking ends (or fails). */
    fun speak(text: String, onDone: () -> Unit = {}) {
        stop()
        val clean = text.replace(Regex("[*_#`>]"), "").trim()
        if (clean.isEmpty()) { onDone(); return }
        val key = keys.key()
        if (key == null || !prefs.humanVoice || System.currentTimeMillis() < pausedUntil) {
            phoneVoice(clean, onDone)
            return
        }
        job = scope.launch {
            val chunks = split(clean)
            val cache = cacheFile(clean, chunks.size)
            var played = false
            try {
                var next = async { load(key, chunks[0], cache) }
                for (i in chunks.indices) {
                    val pcm = next.await()
                    if (i + 1 < chunks.size) next = async { fetch(key, chunks[i + 1]) }
                    if (pcm == null) {
                        if (!played) { pausedUntil = System.currentTimeMillis() + 5 * 60_000 }
                        if (!played) { main.post { phoneVoice(clean, onDone) }; return@launch }
                        break
                    }
                    play(pcm)
                    played = true
                    if (!isActive) return@launch
                }
                main.post(onDone)
            } catch (e: Exception) {
                if (isActive) main.post { if (played) onDone() else phoneVoice(clean, onDone) }
            }
        }
    }

    private fun cacheFile(text: String, chunks: Int): File? =
        if (chunks == 1 && text.length <= 30) File(context.cacheDir, "voice_${prefs.voiceName}_${text.hashCode()}.pcm") else null

    private fun load(key: String, text: String, cache: File?): ByteArray? {
        if (cache != null && cache.length() > 0) return try { cache.readBytes() } catch (_: Exception) { null }
        val pcm = fetch(key, text)
        if (pcm != null && cache != null) try { cache.writeBytes(pcm) } catch (_: Exception) {}
        return pcm
    }

    /** Downloads a short phrase ahead of time so it can be spoken instantly later. */
    fun prefetch(text: String) {
        val key = keys.key() ?: return
        if (!prefs.humanVoice) return
        val cache = cacheFile(text, 1) ?: return
        if (cache.length() > 0) return
        scope.launch { load(key, text, cache) }
    }

    fun stop() {
        job?.cancel()
        job = null
        try { track?.pause(); track?.flush(); track?.release() } catch (_: Exception) {}
        track = null
        engine?.stop()
    }

    fun release() {
        stop()
        scope.cancel()
        engine?.shutdown()
        engine = null
    }

    private fun phoneVoice(text: String, onDone: () -> Unit) {
        val tts = engine
        if (tts == null || !ready) { onDone(); return }
        Speech.prepare(tts, text)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { main.post(onDone) }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { main.post(onDone) }
        })
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "reply")
    }

    private fun split(text: String): List<String> {
        val parts = Regex("(?<=[.!?।])\\s+").split(text)
        val out = mutableListOf<String>()
        var current = ""
        for (p in parts) {
            // First chunk stays short so speech starts quickly.
            val limit = if (out.isEmpty()) 140 else 350
            if (current.isNotEmpty() && current.length + p.length > limit) { out.add(current); current = p }
            else current = if (current.isEmpty()) p else "$current $p"
        }
        if (current.isNotEmpty()) out.add(current)
        return out.ifEmpty { listOf(text) }
    }

    private fun fetch(key: String, text: String): ByteArray? {
        for (offset in TTS_MODELS.indices) {
            val index = (model + offset) % TTS_MODELS.size
            val body = JSONObject()
                .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", if (prefs.friendMode) "Say in a warm, caring, natural human tone: $text" else text)))))
                .put(
                    "generationConfig", JSONObject()
                        .put("responseModalities", JSONArray().put("AUDIO"))
                        .put(
                            "speechConfig", JSONObject().put(
                                "voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", prefs.voiceName))
                            )
                        )
                )
            val connection = URL("https://generativelanguage.googleapis.com/v1beta/models/${TTS_MODELS[index]}:generateContent")
                .openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = 6_000
                connection.readTimeout = 20_000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setRequestProperty("x-goog-api-key", key)
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
                val code = connection.responseCode
                if (code != 200) {
                    val detail = try {
                        JSONObject(connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty())
                            .getJSONObject("error").optString("message").take(100)
                    } catch (e: Exception) { "" }
                    lastIssue = "${TTS_MODELS[index]}: $code $detail".trim()
                    continue
                }
                val reply = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                val data = reply.getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
                    .getJSONArray("parts").getJSONObject(0).getJSONObject("inlineData").getString("data")
                model = index
                lastIssue = ""
                return Base64.decode(data, Base64.DEFAULT)
            } catch (e: Exception) {
                lastIssue = "${TTS_MODELS[index]}: ${e.javaClass.simpleName}"
            } finally {
                connection.disconnect()
            }
        }
        return null
    }

    /** Plays 16-bit mono PCM at 24 kHz and waits until it has finished. */
    private fun play(pcm: ByteArray) {
        val size = maxOf(AudioTrack.getMinBufferSize(24000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), 8192)
        val audio = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            )
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(24000).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            )
            .setBufferSizeInBytes(size)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = audio
        audio.play()
        var offset = 0
        while (offset < pcm.size && scope.isActive && track === audio) {
            val written = audio.write(pcm, offset, minOf(4096, pcm.size - offset))
            if (written <= 0) break
            offset += written
        }
        // Let the last samples play out.
        val frames = pcm.size / 2
        var guard = 0
        while (track === audio && audio.playbackHeadPosition < frames && guard++ < 600) Thread.sleep(20)
        if (track === audio) { try { audio.stop(); audio.release() } catch (_: Exception) {}; track = null }
    }

    companion object {
        private val TTS_MODELS = listOf("gemini-2.5-flash-preview-tts", "gemini-3.1-flash-tts-preview", "gemini-3.8-flash-lite-tts", "gemini-3.8-flash-tts")
        @Volatile private var model = 0
        @Volatile private var pausedUntil = 0L

        /** What went wrong last time the natural voice was tried (empty if it worked). Shown in Settings. */
        @Volatile var lastIssue = ""

        fun resetPause() { pausedUntil = 0L }
    }
}

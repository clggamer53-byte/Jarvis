package com.jarvis.ai.voice

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.jarvis.ai.data.SecureFile
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingManager
import java.nio.ByteBuffer

/**
 * Compares a voice with the one you registered. This is a convenience filter,
 * NOT a security lock: a recording of your voice can fool it. Calls and messages
 * still ask for your tap.
 */
class VoiceLock(context: Context) {
    private val appContext = context.applicationContext
    private val store = SecureFile(appContext, "voice.bin")
    private var extractor: SpeakerEmbeddingExtractor? = null
    private var saved: List<FloatArray>? = null

    fun enrolled() = store.exists()

    private fun extractor(): SpeakerEmbeddingExtractor =
        extractor ?: SpeakerEmbeddingExtractor(
            appContext.assets,
            SpeakerEmbeddingExtractorConfig(model = "speaker.onnx", numThreads = 2)
        ).also { extractor = it }

    private fun embed(samples: FloatArray): FloatArray {
        val engine = extractor()
        val stream = engine.createStream()
        try {
            stream.acceptWaveform(samples, SAMPLE_RATE)
            stream.inputFinished()
            return engine.compute(stream)
        } finally {
            stream.release()
        }
    }

    /** Saves the voice from a few recordings, encrypted. */
    fun enrol(clips: List<FloatArray>) {
        val list = clips.map { embed(it) }
        val dim = list.first().size
        val buffer = ByteBuffer.allocate(8 + 4 * dim * list.size)
        buffer.putInt(dim).putInt(list.size)
        list.forEach { e -> e.forEach { buffer.putFloat(it) } }
        store.write(buffer.array())
        saved = list
    }

    private fun load(): List<FloatArray>? {
        saved?.let { return it }
        val bytes = store.read() ?: return null
        val buffer = ByteBuffer.wrap(bytes)
        val dim = buffer.getInt()
        val count = buffer.getInt()
        return List(count) { FloatArray(dim) { buffer.getFloat() } }.also { saved = it }
    }

    /** True if this audio sounds like the registered voice. */
    fun matches(clip: FloatArray): Boolean {
        val voices = load() ?: return false
        val manager = SpeakerEmbeddingManager(voices.first().size)
        try {
            manager.add("owner", voices.toTypedArray())
            return manager.search(embed(clip), THRESHOLD) == "owner"
        } finally {
            manager.release()
        }
    }

    fun delete() {
        store.delete()
        saved = null
    }

    fun release() {
        extractor?.release()
        extractor = null
    }

    companion object {
        const val SAMPLE_RATE = 16000
        const val THRESHOLD = 0.45f

        /** Records for a few seconds. Needs the microphone permission. Blocks until done. */
        fun record(seconds: Int): FloatArray? {
            val size = SAMPLE_RATE * seconds
            val minimum = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            val recorder = AudioRecord(
                MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, 8000)
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                return null
            }
            val out = FloatArray(size)
            val chunk = ShortArray(1600)
            var filled = 0
            try {
                recorder.startRecording()
                while (filled < size) {
                    val n = recorder.read(chunk, 0, minOf(chunk.size, size - filled))
                    if (n <= 0) return null
                    for (i in 0 until n) out[filled + i] = chunk[i] / 32768f
                    filled += n
                }
            } finally {
                recorder.stop()
                recorder.release()
            }
            return out
        }
    }
}

package com.mobilerun.portal.speech.tts

import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock
import com.k2fsa.sherpa.onnx.GeneratedAudio
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig

/** Used only on a worker thread, after an explicit handset speed test. */
internal class TajikReplyVoice private constructor(private val voice: OfflineTts, val loadMs: Long) : AutoCloseable {
    data class Chunk(val audio: GeneratedAudio, val elapsedMs: Long) {
        val valid = audio.sampleRate == 16000 && audio.samples.isNotEmpty() && audio.samples.all(Float::isFinite) &&
            audio.samples.any { kotlin.math.abs(it) > 0.01f }
        val fast = valid && TajikSpeed.warm(elapsedMs, audio.samples.size, audio.sampleRate)
    }

    fun generate(text: String): Chunk {
        val start = SystemClock.elapsedRealtime()
        val audio = voice.generate(text, 0, 1.0f)
        return Chunk(audio, SystemClock.elapsedRealtime() - start)
    }

    override fun close() = voice.release()

    companion object {
        fun open(context: Context): TajikReplyVoice {
            check(TajikVoiceAssets.supported() && TajikVoiceAssets.ready(context))
            val am = context.getSystemService(ActivityManager::class.java)
            val memory = ActivityManager.MemoryInfo().apply { am?.getMemoryInfo(this) }
            check(!memory.lowMemory && memory.availMem >= 600L * 1024 * 1024) { "Insufficient memory" }
            val start = SystemClock.elapsedRealtime()
            val model = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = TajikVoiceAssets.model(context).absolutePath,
                    tokens = TajikVoiceAssets.tokens(context).absolutePath,
                ),
                numThreads = 2, debug = false, provider = "cpu",
            )
            return TajikReplyVoice(
                OfflineTts(config = OfflineTtsConfig(model = model, maxNumSentences = 1)),
                SystemClock.elapsedRealtime() - start,
            )
        }
    }
}

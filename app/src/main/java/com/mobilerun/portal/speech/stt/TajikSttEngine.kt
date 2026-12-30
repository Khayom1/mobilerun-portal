package com.mobilerun.portal.speech.stt

import android.os.Build
import android.os.Process
import android.os.SystemClock
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import java.io.File

/** Loaded only in the optional foreground dictation worker, then released on close. */
internal class TajikSttEngine(model: File) : AutoCloseable {
    data class Result(val text: String, val decodeMs: Long, val audioMs: Long) {
        val rtf get() = if (audioMs > 0) decodeMs.toDouble() / audioMs else 0.0
    }

    private val started = SystemClock.elapsedRealtimeNanos()
    private val recognizer = OfflineRecognizer(config = OfflineRecognizerConfig(
        featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80, dither = 0f),
        modelConfig = OfflineModelConfig(
            transducer = OfflineTransducerModelConfig(
                encoder = File(model, "encoder.int8.onnx").absolutePath,
                decoder = File(model, "decoder.onnx").absolutePath,
                joiner = File(model, "joiner.int8.onnx").absolutePath,
            ),
            tokens = File(model, "tokens.txt").absolutePath,
            numThreads = 2,
            provider = "cpu",
            modelType = "transducer",
            modelingUnit = "cjkchar",
            debug = false,
        ),
        decodingMethod = "greedy_search",
    ))
    val initMs = (SystemClock.elapsedRealtimeNanos() - started) / 1_000_000L

    fun recognize(samples: FloatArray): Result {
        require(samples.isNotEmpty() && samples.size <= SAMPLE_RATE * MAX_SECONDS)
        val stream = recognizer.createStream()
        val begin = SystemClock.elapsedRealtimeNanos()
        try {
            stream.acceptWaveform(samples, SAMPLE_RATE)
            recognizer.decode(stream)
            val text = recognizer.getResult(stream).text.trim()
            return Result(text, (SystemClock.elapsedRealtimeNanos() - begin) / 1_000_000L, samples.size * 1000L / SAMPLE_RATE)
        } finally { stream.release() }
    }
    override fun close() = recognizer.release()

    companion object {
        const val SAMPLE_RATE = 16_000
        const val MAX_SECONDS = 8
        /** ARM64 tested artifact; disclose unsupported or unverified 32-bit architectures. */
        fun supported() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Process.is64Bit() && Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a"
    }
}

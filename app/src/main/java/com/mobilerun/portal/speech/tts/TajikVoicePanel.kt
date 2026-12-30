package com.mobilerun.portal.speech.tts

import android.app.Activity
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mobilerun.portal.R
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Explicit experimental setup, never loaded at app startup or downloaded in a live session. */
internal object TajikVoicePanel {
    private val busy = AtomicBoolean(false)

    fun show(activity: Activity) {
        if (!TajikVoiceAssets.supported() || busy.get()) {
            MaterialAlertDialogBuilder(activity).setMessage(R.string.tajik_tts_unavailable)
                .setPositiveButton(android.R.string.ok, null).show()
            return
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.tajik_tts_title)
            .setMessage(activity.getString(R.string.tajik_tts_disclosure) + "\n\n" +
                activity.getString(if (TajikVoiceAssets.enabled(activity)) R.string.tajik_tts_enabled else R.string.tajik_tts_disabled))
            .setPositiveButton(R.string.tajik_tts_test) { _, _ -> benchmark(activity) }
            .setNeutralButton(R.string.tajik_tts_disable) { _, _ -> TajikVoiceAssets.enable(activity, false) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun benchmark(activity: Activity) {
        if (!busy.compareAndSet(false, true)) return
        val app = activity.applicationContext
        val download = TajikVoiceAssets.Download()
        val canceled = AtomicBoolean(false)
        val handler = Handler(Looper.getMainLooper())
        // A retest must pass again. No fallback to a stale successful measurement.
        TajikVoiceAssets.enable(app, false)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.tajik_tts_title)
            .setMessage(R.string.tajik_tts_preparing)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.setOnDismissListener { canceled.set(true); download.cancel() }
        dialog.show()
        val update: (Int) -> Unit = { message ->
            handler.post { if (!canceled.get() && dialog.isShowing) dialog.setMessage(activity.getString(message)) }
        }

        thread(name = "TajikVoiceTest", isDaemon = true) {
            try {
                download.fetch(app)
                if (canceled.get()) return@thread
                update(R.string.tajik_tts_measuring)
                var valid = false
                var summary = ""
                var preview: com.k2fsa.sherpa.onnx.GeneratedAudio? = null
                TajikReplyVoice.open(app).use { engine ->
                    val cold = engine.generate("Салом Хайём")
                    if (canceled.get()) return@thread
                    val warm = engine.generate("Бо тоҷикӣ ёрӣ медиҳам")
                    val coldTotal = engine.loadMs + cold.elapsedMs
                    valid = cold.valid && cold.fast && warm.fast && TajikSpeed.cold(coldTotal)
                    summary = app.getString(R.string.tajik_tts_result, coldTotal, cold.elapsedMs, warm.elapsedMs)
                    if (cold.valid) preview = cold.audio
                }
                if (!canceled.get()) preview?.let { play(it, canceled) }
                handler.post {
                    if (canceled.get() || activity.isFinishing || activity.isDestroyed || !dialog.isShowing) return@post
                    dialog.dismiss()
                    MaterialAlertDialogBuilder(activity)
                        .setTitle(if (valid) R.string.tajik_tts_pass else R.string.tajik_tts_slow)
                        .setMessage(summary + "\n" + activity.getString(if (valid) R.string.tajik_tts_pass_note else R.string.tajik_tts_slow_note))
                        .apply {
                            if (valid) setPositiveButton(R.string.tajik_tts_enable) { _, _ -> TajikVoiceAssets.enable(app, true) }
                        }
                        .setNegativeButton(R.string.tajik_tts_close, null)
                        .show()
                }
            } catch (_: Exception) {
                update(R.string.tajik_tts_failed)
            } catch (_: LinkageError) {
                update(R.string.tajik_tts_unavailable)
            } finally {
                busy.set(false)
            }
        }
    }

    /** Only a fixed, generated preview. No conversation text leaves the phone. */
    private fun play(audio: com.k2fsa.sherpa.onnx.GeneratedAudio, canceled: AtomicBoolean) {
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(audio.sampleRate)
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(audio.samples.size * 4)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        try {
            val written = track.write(audio.samples, 0, audio.samples.size, AudioTrack.WRITE_BLOCKING)
            if (written <= 0 || canceled.get()) return
            track.play()
            val deadline = SystemClock.elapsedRealtime() + written * 1000L / audio.sampleRate + 1000L
            while (!canceled.get() && track.playbackHeadPosition < written && SystemClock.elapsedRealtime() < deadline) {
                Thread.sleep(20L)
            }
        } finally {
            runCatching { track.stop() }
            track.release()
        }
    }
}

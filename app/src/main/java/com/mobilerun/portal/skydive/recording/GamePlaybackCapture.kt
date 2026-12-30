package com.mobilerun.portal.skydive.recording

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.os.Process
import androidx.annotation.RequiresApi
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Optional playback-only PCM reader under the existing, user-consented MediaProjection.
 * No second MediaProjection, no second microphone, no call/communication audio; apps may opt out.
 * Failure only disables game/media sound. The live session and mic/reply lanes continue.
 */
@RequiresApi(29)
internal class GamePlaybackCapture(
    private val projection: MediaProjection,
    private val recorder: SessionRecorder,
) {
    private val running = AtomicBoolean(true)
    @Volatile private var source: AudioRecord? = null

    fun start() {
        thread(name = "MissMinutesGameAudio", isDaemon = true) {
            var input: AudioRecord? = null
            try {
                val rate = 48_000
                val channels = 2
                val config = AudioPlaybackCaptureConfiguration.Builder(projection)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .excludeUid(Process.myUid())
                    .build()
                val minimum = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
                if (minimum <= 0 || !running.get() || !recorder.accepting) return@thread
                val bytes = rate * channels * 2 / 50
                val record = AudioRecord.Builder()
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setBufferSizeInBytes(maxOf(minimum * 2, bytes * 4))
                    .setAudioPlaybackCaptureConfig(config)
                    .build()
                input = record
                source = record
                if (record.state != AudioRecord.STATE_INITIALIZED || !running.get() || !recorder.accepting) return@thread
                record.startRecording()
                val pcm = ByteArray(bytes)
                while (running.get() && recorder.accepting) {
                    val n = record.read(pcm, 0, pcm.size, AudioRecord.READ_BLOCKING)
                    if (n <= 0) break
                    val length = n - n % (channels * 2)
                    if (length > 0 && running.get() && recorder.accepting) {
                        val at = System.nanoTime() - length.toLong() * 1_000_000_000L / (rate * channels * 2L)
                        recorder.offerGame(pcm.copyOf(length), rate, channels, at)
                    }
                }
            } catch (_: Exception) {
                // Device/app policy may not allow playback capture. Never disrupt the assistant.
            } finally {
                source = null
                input?.let { record ->
                    runCatching { if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) record.stop() }
                    runCatching { record.release() }
                }
            }
        }
    }

    fun close() {
        running.set(false)
        // Unblock read without waiting for the thread or delaying live-session teardown.
        val current = source ?: return
        thread(name = "MissMinutesGameAudioStop", isDaemon = true) {
            runCatching { if (current.recordingState == AudioRecord.RECORDSTATE_RECORDING) current.stop() }
        }
    }
}

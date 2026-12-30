package com.mobilerun.portal.speech.stt

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.os.SystemClock
import android.media.AudioRecord
import android.media.MediaRecorder

/** No file, stream or upload: an eight-second maximum in-memory PCM clip. */
internal class ShortMicRecording {
    @Volatile private var stopRequested = false
    @Volatile private var aborted = false
    @Volatile private var recorder: AudioRecord? = null

    fun stop() { stopRequested = true }
    fun cancel() {
        aborted = true
        stopRequested = true
        runCatching { recorder?.stop() }
    }

    @SuppressLint("MissingPermission") // checked at the explicit Activity record action
    fun capture(stillAllowed: () -> Boolean, onRecording: () -> Unit): FloatArray? {
        if (aborted) return null
        val rate = TajikSttEngine.SAMPLE_RATE
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(min > 0)
        val device = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(min * 2, 4096),
        )
        recorder = device
        val pcm = ShortArray(rate * TajikSttEngine.MAX_SECONDS)
        var offset = 0
        val endpoint = ShortSpeechEnd()
        try {
            check(device.state == AudioRecord.STATE_INITIALIZED && device.sampleRate == rate)
            if (aborted || !stillAllowed()) return null
            device.startRecording()
            check(device.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            onRecording()
            // Bounded blocking reads of ~40 ms; silence auto-ends only after speech was detected.
            val deadline = SystemClock.elapsedRealtime() + TajikSttEngine.MAX_SECONDS * 1000L
            while (!stopRequested && offset < pcm.size && SystemClock.elapsedRealtime() < deadline) {
                if (!stillAllowed()) return null
                val count = device.read(pcm, offset, minOf(640, pcm.size - offset), AudioRecord.READ_BLOCKING)
                if (aborted) return null
                if (count < 0) error("Audio read failed")
                if (count == 0) { Thread.sleep(10); continue }
                val ended = endpoint.add(pcm, offset, count)
                offset += count
                if (ended) break
            }
            if (aborted || !stillAllowed() || !endpoint.heardSpeech) return null
            return FloatArray(offset) { pcm[it] / 32768f }
        } finally {
            // Release the native microphone before allowing normal voice to resume.
            runCatching { device.stop() }
            recorder = null
            runCatching { device.release() }
            pcm.fill(0)
        }
    }
}

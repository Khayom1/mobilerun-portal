package com.mobilerun.portal.speech.stt

import kotlin.math.sqrt

/** Small local energy endpointer, only used during an explicitly armed short recording. */
internal class ShortSpeechEnd {
    private var noise = 120.0
    private var voiced = 0
    private var quietAfterVoice = 0
    var heardSpeech = false
        private set

    fun add(buffer: ShortArray, offset: Int, count: Int): Boolean {
        require(count >= 0 && offset >= 0 && offset + count <= buffer.size)
        if (count == 0) return false
        var squared = 0L
        for (i in offset until offset + count) {
            val x = buffer[i].toLong()
            squared += x * x
        }
        val rms = sqrt(squared.toDouble() / count)
        val threshold = maxOf(320.0, noise * 2.6)
        if (rms >= threshold) {
            voiced += count
            quietAfterVoice = 0
            if (voiced >= MIN_VOICE_SAMPLES) heardSpeech = true
        } else {
            if (!heardSpeech) noise = (0.9 * noise + 0.1 * rms).coerceIn(70.0, 600.0)
            if (heardSpeech) quietAfterVoice += count else voiced = 0
        }
        return heardSpeech && quietAfterVoice >= END_SILENCE_SAMPLES
    }

    companion object {
        const val MIN_VOICE_SAMPLES = 2_560 // 160 ms
        const val END_SILENCE_SAMPLES = 11_200 // 700 ms
    }
}

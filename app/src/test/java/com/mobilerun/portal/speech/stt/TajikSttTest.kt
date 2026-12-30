package com.mobilerun.portal.speech.stt

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class TajikSttTest {
    @Test fun pinnedAssetsNoMutableBranch() {
        assertEquals(73_234_117L, TajikModelSpec.files.sumOf { it.bytes })
        assertEquals(TajikModelSpec.TOTAL_BYTES, TajikModelSpec.files.sumOf { it.bytes })
        assertEquals(4, TajikModelSpec.files.size)
        assertTrue(TajikModelSpec.files.all { it.url.startsWith("https://huggingface.co/krut42/voice-zipformer-tg-int8/resolve/") &&
            it.url.contains(TajikModelSpec.REVISION) && it.sha256.matches(Regex("[a-f0-9]{64}")) })
    }

    @Test fun integrityRejectsWrongContentAndPartialFiles() {
        val file = File.createTempFile("stt-integrity", ".tmp")
        try {
            val asset = TajikModelSpec.Asset("sample", 3, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
            file.writeText("ab")
            assertFalse(asset.verify(file))
            file.writeText("xyz")
            assertFalse(asset.verify(file))
            file.writeText("abc")
            assertTrue(asset.verify(file))
            assertFalse(TajikModelSpec.sizesMatch(file.parentFile))
        } finally { file.delete() }
    }

    @Test fun voiceMustPrecedeBoundedSilenceEndpoint() {
        val end = ShortSpeechEnd()
        val silence = ShortArray(640)
        val speech = ShortArray(640) { if (it % 2 == 0) 2_000 else -2_000 }
        repeat(20) { assertFalse(end.add(silence, 0, silence.size)) }
        assertFalse(end.heardSpeech)
        repeat(4) { assertFalse(end.add(speech, 0, speech.size)) }
        assertTrue(end.heardSpeech)
        repeat(17) { assertFalse(end.add(silence, 0, silence.size)) }
        assertTrue(end.add(silence, 0, silence.size))
    }

    @Test fun transientNoiseDoesNotAutoEnd() {
        val end = ShortSpeechEnd()
        val noise = ShortArray(640) { 2_000 }
        val silence = ShortArray(640)
        end.add(noise, 0, noise.size)
        repeat(30) { assertFalse(end.add(silence, 0, silence.size)) }
        assertFalse(end.heardSpeech)
    }

    @Test fun autoSendRequiresExplicitOptInFastNonblankAndSameSession() {
        assertTrue(DictationPolicy.mayAutoSend(true, "Салом", 0.5, true))
        assertFalse(DictationPolicy.mayAutoSend(false, "Салом", 0.01, true))
        assertFalse(DictationPolicy.mayAutoSend(true, "", 0.01, true))
        assertFalse(DictationPolicy.mayAutoSend(true, "Салом", 0.501, true))
        assertFalse(DictationPolicy.mayAutoSend(true, "Салом", 0.01, false))
        assertFalse(DictationPolicy.mayAutoSend(true, "Салом", Double.NaN, true))
    }
}

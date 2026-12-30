package com.mobilerun.portal.speech.tts

import org.junit.Test
import org.junit.Assert.*
import java.util.Locale
import com.mobilerun.portal.skydive.ReplyLanguage

class TajikTextTest {
    @Test fun routesActualTajikWithoutRussianSubstitution() {
        assertTrue(TajikText.positive("Ман бо забони тоҷикӣ сухан мегӯям"))
        assertTrue(TajikText.positive("Салом"))
        assertFalse(TajikText.positive("Привет, включи музыку"))
        assertFalse(TajikText.positive("Hello, I'm setting it up"))
        assertFalse(TajikText.positive("Қазақ тілінде сөйлеймін"))
        val reading = ReplyLanguage.reading("Ҷавоб бо тоҷикӣ", { null }) {
            listOf(Locale.forLanguageTag("ru") to 0.99f)
        }
        assertEquals("tg", reading.language?.language)
        assertNull(reading.phonon)
    }

    @Test fun normalizesButDoesNotDropLettersOrNumbers() {
        assertEquals(listOf("салом хайём"), TajikText.chunks("Салом, Хайём."))
        assertEquals("панҷ нуқта ду фоиз", TajikText.chunks("5.2%")!!.joinToString(" "))
        val words = "Ман мехоҳам бо забони тоҷикӣ сухан гӯям ва ба саволҳо ҷавоб гирам."
        val chunks = TajikText.chunks(words)!!
        assertTrue(chunks.all { it.length <= 24 })
        assertEquals(words.lowercase().trimEnd('.'), chunks.joinToString(" "))
        assertNull(TajikText.chunks("Салом, Galaxy A35"))
        assertNull(TajikText.chunks("x".repeat(100)))
    }

    @Test fun gateChecksColdAndSustainableSpeed() {
        assertTrue(TajikSpeed.cold(2200L))
        assertFalse(TajikSpeed.cold(2201L))
        assertTrue(TajikSpeed.warm(700, 16000, 16000))
        assertFalse(TajikSpeed.warm(801, 16000, 16000))
        assertFalse(TajikSpeed.warm(1300, 32000, 16000))
        assertFalse(TajikSpeed.warm(0, 0, 16000))
        assertFalse(TajikSpeed.warm(0, 16000, 0))
    }
}

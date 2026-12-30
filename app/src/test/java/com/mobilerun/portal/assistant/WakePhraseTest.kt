package com.mobilerun.portal.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakePhraseTest {
    @Test fun allRequestedAliases() {
        for (phrase in listOf("Miss Minutes", "мисс минутка", "мисс минут")) assertTrue(WakePhrase.matches(phrase))
    }
    @Test fun ignoresCaseAndRecognizerPunctuation() {
        for (phrase in listOf("  МИСС, минутка! ", "Miss\u00a0Minutes.", "«Мисс минут»"))
            assertTrue(WakePhrase.matches(phrase))
    }
    @Test fun rejectsUnrelatedOrEmbeddedSpeech() {
        for (phrase in listOf("don't say Miss Minutes", "мисс минутку", "мисс", "мы с минуту", "minutes", ""))
            assertFalse(WakePhrase.matches(phrase))
        assertFalse(WakePhrase.matches(null))
    }
}

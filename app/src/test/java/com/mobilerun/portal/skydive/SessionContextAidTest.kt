package com.mobilerun.portal.skydive

import org.junit.Assert.*
import org.junit.Test

class SessionContextAidTest {
    @Test fun exactExplicitContinuationInThreeLanguages() {
        for (phrase in listOf("Continue", "continue task", "продолжай", "Продолжить задачу", "идома", "Идомаи вазифа"))
            assertTrue(SessionContextAid.isContinuation(phrase))
        for (phrase in listOf("continue with other settings", "идома баъд аз тасдиқ", "don't continue", "", "please продолжай"))
            assertFalse(SessionContextAid.isContinuation(phrase))
    }

    @Test fun boundedClippedAndConsecutiveDuplicates() {
        val aid = SessionContextAid()
        val snippets = (0..15).map { "Opened the option " + ('a'.code + it).toChar() }
        snippets.forEach { aid.displayed(it) }
        aid.displayed(snippets.last())
        val recap = aid.continueText("continue")
        assertFalse(recap.contains(snippets.first()))
        assertTrue(recap.contains(snippets.last()))
        assertEquals(SessionContextAid.MAX_EXCERPTS, recap.lineSequence().count { it.startsWith("Assistant text shown: ") })
        val clipped = SessionContextAid.safeExcerpt("Read the item. ".repeat(24))!!
        assertTrue(clipped.length <= SessionContextAid.MAX_SNIPPET_CHARS)
        assertTrue(clipped.endsWith("[excerpt]"))
        assertNull(SessionContextAid.safeExcerpt("Read this. ".repeat(60)))
    }

    @Test fun rejectsSensitiveLookingAndUnhelpfulText() {
        val snippets = listOf(
            "My password is huntertwo", "Use the API key from settings", "Введите код доступа",
            "Рамзро ворид кун", "Open account alice@example.test", "Go to https://example.test",
            "My number is 123456", "Paste key abcd1234", "Copied the access_token",
            "AbCdEfGhIjKlMnOpQrStUvWxYz012345", "ok",
        )
        snippets.forEach { assertNull(it, SessionContextAid.safeExcerpt(it)) }
        assertEquals("Open the settings page", SessionContextAid.safeExcerpt("Open   the settings page"))
        assertNotNull(SessionContextAid.safeExcerpt("Танзимоти телефонро кушо"))
    }

    @Test fun includesOnlyObservedExcerptsAndClears() {
        val aid = SessionContextAid()
        aid.accepted(SessionContextAid.safeExcerpt("Open the settings page"))
        aid.displayed("Opened the settings")
        aid.displayed("My password is hidden")
        val recap = aid.continueText("идома")
        assertTrue(recap.startsWith("идома"))
        assertTrue(recap.contains("Accepted user task: Open the settings page"))
        assertTrue(recap.contains("Assistant text shown: Opened the settings"))
        assertFalse(recap.contains("hidden"))
        assertTrue(recap.contains("do not repeat completed actions"))
        aid.clear()
        assertEquals("идома", aid.continueText("идома"))
        assertEquals("continue", SessionContextAid().continueText("continue"))
    }
}

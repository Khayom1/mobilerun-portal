package com.mobilerun.portal.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeLanguagesTest {
    @Test fun requiresBothInstalledLanguagePacks() {
        assertTrue(WakeLanguages.hasBothOfflineModels(listOf("en-US", "ru-RU")))
        assertTrue(WakeLanguages.hasBothOfflineModels(listOf("ru-RU", "en-US", "ko-KR")))
        assertFalse(WakeLanguages.hasBothOfflineModels(listOf("en-US")))
        assertFalse(WakeLanguages.hasBothOfflineModels(listOf("ru-RU")))
        assertFalse(WakeLanguages.hasBothOfflineModels(emptyList()))
    }

    @Test fun normalizationAndExactRequestedTags() {
        assertTrue(WakeLanguages.hasBothOfflineModels(listOf("EN-us", "RU-ru")))
        assertFalse(WakeLanguages.hasBothOfflineModels(listOf("en-GB", "ru-RU")))
        assertFalse(WakeLanguages.hasBothOfflineModels(listOf("en", "ru")))
    }
}

package com.mobilerun.portal.assistant

import java.util.Locale

internal object WakeLanguages {
    // Exact tags match the two explicit speech-pack modes and the auto-switch allowlist.
    val tags = listOf("en-US", "ru-RU")

    fun hasBothOfflineModels(installed: List<String>): Boolean {
        val normalized = installed.map { Locale.forLanguageTag(it).toLanguageTag() }.toSet()
        return normalized.containsAll(tags)
    }
}

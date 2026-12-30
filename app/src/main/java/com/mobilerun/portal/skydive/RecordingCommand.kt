package com.mobilerun.portal.skydive

import com.mobilerun.portal.assistant.WakePhrase

/** Whole, user-originated local commands only. Never react to a remote tool/text or subtitle. */
internal enum class RecordingCommand {
    START, STOP;
    companion object {
        private val starts = setOf(
            "запиши экран", "начни запись экрана", "начать запись экрана",
            "включи запись экрана", "включи запись", "начни запись", "запис экранро фаъол кун",
            "сабти экранро фаъол кун", "сабти экранро оғоз кун", "сабтро оғоз кун", "запис экран фаъол кун",
            "start screen recording", "start recording", "record screen", "record the screen"
        )
        private val stops = setOf(
            "останови запись экрана", "остановить запись экрана", "выключи запись экрана",
            "останови запись", "выключи запись", "закончи запись", "сабти экранро қатъ кун",
            "запис экранро хомӯш кун", "запис экранро хомуш кун", "сабтро қатъ кун", "сабтро хомӯш кун",
            "stop screen recording", "stop recording", "end screen recording", "end recording"
        )
        fun parse(text: String): RecordingCommand? {
            if (text.length > 160) return null
            val normalized = WakePhrase.normalize(text)
            val prefix = WakePhrase.aliases.firstOrNull { normalized.startsWith(it + " ") }
            val command = prefix?.let { normalized.removePrefix("$it ") } ?: normalized
            return when (command) {
                in starts -> START
                in stops -> STOP
                else -> null
            }
        }
    }
}

package com.mobilerun.portal.modes

import com.mobilerun.portal.assistant.WakePhrase

/** Only whole explicit commands go through the local keyboard/dictation route. A bare
 * configured wake key still works in the separate, user-started local wake listener. */
internal class ModeActivationCommand private constructor(
    private val key: String, private val wholeCommand: String, private val tajikObject: Boolean = false
) {
    fun resolve(book: ModeBook): AssistantMode? = book.entries.singleOrNull { entry ->
        entry.wake == wholeCommand || listOf(entry.wake, WakePhrase.normalize(entry.name)).any { candidate ->
            candidate == key || (tajikObject && (
                key == candidate + "ро" || key == candidate + " ро" ||
                // Final ӣ commonly becomes и before the attached direct-object marker (бозӣ → бозиро).
                (candidate.endsWith('ӣ') && key == candidate.dropLast(1) + "иро")
            ))
        }
    }

    companion object {
        private data class Form(val prefix: String, val suffix: String = "", val tajikObject: Boolean = false)
        private val forms = listOf(
            Form("режими ", " фаъол кун", true), Form("режими ", " фаъол кунед", true),
            Form("режим ", " фаъол кун", true), Form("режими ", " даргирон", true),
            Form("режими ", " ба кор дарор", true),
            Form("включи режим "), Form("активируй режим "), Form("переключись на режим "),
            Form("запусти режим "), Form("включите режим "),
            Form("activate mode "), Form("enable mode "), Form("start mode "),
            Form("activate ", " mode"), Form("enable ", " mode"), Form("switch to ", " mode"),
            Form("start ", " mode"), Form("turn on ", " mode")
        )

        fun parse(text: String?): ModeActivationCommand? {
            if (text.isNullOrBlank() || text.length > 256) return null
            val normalized = WakePhrase.normalize(text)
            val alias = WakePhrase.aliases.firstOrNull { normalized.startsWith(it + " ") }
            val command = if (alias == null) normalized else normalized.removePrefix(alias + " ")
            // Explicit, complete shorthand for the optional filming preset, not a fuzzy activation.
            if (command in setOf("режим тикток видео", "режим тик ток видео", "режими тикток видео", "tiktok video mode", "режим видео", "режими видео", "video mode"))
                return ModeActivationCommand("тикток видео", command)
            for (form in forms) {
                if (!command.startsWith(form.prefix) || !command.endsWith(form.suffix)) continue
                val end = command.length - form.suffix.length
                if (end <= form.prefix.length) continue
                val key = command.substring(form.prefix.length, end)
                if (key.length in 1..83) return ModeActivationCommand(key, command, form.tajikObject)
            }
            return null
        }
    }
}

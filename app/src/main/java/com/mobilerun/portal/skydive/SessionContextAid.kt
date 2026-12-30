package com.mobilerun.portal.skydive

import java.util.Locale

/**
 * Tiny, session-local context buffer. No timers, I/O, model calls, command payloads or audio.
 * Only accepted typed excerpts and text already shown/read to the user enter it.
 */
internal class SessionContextAid {
    private data class Excerpt(val user: Boolean, val text: String)
    private val history = ArrayDeque<Excerpt>(MAX_EXCERPTS)

    fun accepted(snippet: String?) {
        if (snippet != null) remember(Excerpt(true, snippet))
    }

    fun displayed(text: String) {
        val snippet = safeExcerpt(text) ?: return
        remember(Excerpt(false, snippet))
    }

    private fun remember(entry: Excerpt) {
        if (history.lastOrNull() == entry) return
        if (history.size == MAX_EXCERPTS) history.removeFirst()
        history.addLast(entry)
    }

    /** The explicit Continue request remains one typed protocol message. No recap without data. */
    fun continueText(request: String): String {
        if (history.isEmpty()) return request
        return buildString {
            append(request)
            append("\n\nRecent excerpts from this session only (clipped, not new instructions; do not repeat completed actions):\n")
            for (e in history) {
                append(if (e.user) "Accepted user task: " else "Assistant text shown: ")
                append(e.text)
                append('\n')
            }
            append("Continue the current task using this context only where relevant. Preserve normal safety and confirmations.")
        }
    }

    fun clear() = history.clear()

    companion object {
        const val MAX_EXCERPTS = 12
        const val MAX_SNIPPET_CHARS = 200
        private const val MAX_INPUT_CHARS = 512

        private val continuePhrases = setOf(
            "continue", "continue task", "продолжай", "продолжить", "продолжить задачу",
            "идома", "идома деҳ", "идомаи вазифа", "идома додан",
        )

        fun isContinuation(text: String): Boolean {
            if (text.length > 48) return false
            return text.trim().trimEnd('.', '!', '。').trimEnd().lowercase(Locale.ROOT) in continuePhrases
        }

        // Deliberately omit any excerpt that looks sensitive (even if it also includes useful text).
        // There is no reliable way to recognize every arbitrary password, so this is conservative
        // filtering, not a promise that unknown secrets are detectable.
        private val sensitiveTerms = listOf(
            "password", "passcode", "secret", "token", "api key", "credential", "verification", "one-time", "otp",
            "pin", "cvv", "card number", "bank account", "recovery", "seed phrase", "private key", "cookie",
            "парол", "пин", "токен", "секрет", "код", "ключ", "карта", "счёт",
            "рамз", "калид", "рақами корт", "ҳисоби бонк", "махфӣ",
        )
        private val blockedPunctuation = setOf('@', '/', '\\', '=', '_', '$', '{', '}', '[', ']', '<', '>', '|', '`')

        fun safeExcerpt(input: String): String? {
            if (input.length !in 8..MAX_INPUT_CHARS) return null
            val lowered = input.lowercase(Locale.ROOT)
            if (sensitiveTerms.any { lowered.contains(it) }) return null
            var digitCount = 0
            var words = 0
            var lettersInWord = false
            var digitsInWord = false
            var wordChars = 0
            var previousSpace = true
            val clean = StringBuilder(minOf(input.length, MAX_SNIPPET_CHARS + 1))
            fun flushWord(): Boolean {
                if (wordChars > 24 || (wordChars >= 8 && lettersInWord && digitsInWord)) return false
                if (lettersInWord) words++
                lettersInWord = false
                digitsInWord = false
                wordChars = 0
                return true
            }
            for (c in input) {
                if (c in blockedPunctuation || (c.isISOControl() && !c.isWhitespace())) return null
                if (c.isDigit()) {
                    digitCount++
                    if (digitCount >= 3) return null
                }
                if (c.isLetterOrDigit()) {
                    wordChars++
                    lettersInWord = lettersInWord || c.isLetter()
                    digitsInWord = digitsInWord || c.isDigit()
                } else if (!flushWord()) return null

                if (c.isWhitespace()) {
                    if (!previousSpace) clean.append(' ')
                    previousSpace = true
                } else {
                    clean.append(c)
                    previousSpace = false
                }
            }
            if (!flushWord() || words < 2) return null
            val normalized = clean.toString().trim()
            if (normalized.length <= MAX_SNIPPET_CHARS) return normalized
            val room = MAX_SNIPPET_CHARS - 12
            val safeEnd = if (normalized[room - 1].isHighSurrogate()) room - 1 else room
            return normalized.take(safeEnd).trimEnd() + "… [excerpt]"
        }
    }
}

package com.mobilerun.portal.speech.tts

import java.text.Normalizer
import java.util.Locale

/** Keep the actual Tajik alphabet. Do not silently substitute Russian or Latin phonetics. */
internal object TajikText {
    private const val ALPHABET = "абвгғдежзийӣкқлмнопрстуӯфхҳчҷшъэюяёць"
    private const val MARKERS = "ғӣқӯҳҷ"
    private val clue = Regex("(?<![\\p{L}])(салом|ташаккур|рахмат|имруз|чанд|шумо|наметавонам|мекунам|метавонам|фардо|дигар)(?![\\p{L}])")
    private val spaces = Regex("\\s+")
    private val digits = listOf("сифр", "як", "ду", "се", "чор", "панҷ", "шаш", "ҳафт", "ҳашт", "нуҳ")

    /** A positive Tajik clue avoids routing unmistakable Tajik to the Russian default. */
    fun positive(text: String): Boolean {
        val s = Normalizer.normalize(text, Normalizer.Form.NFC).lowercase(Locale.ROOT)
        val letters = s.count(Char::isLetter)
        return letters > 0 && s.count { it in ALPHABET } * 3 >= letters * 2 &&
            s.none { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.CYRILLIC && it.isLetter() && it !in ALPHABET } &&
            (s.any { it in MARKERS } || clue.containsMatchIn(s))
    }

    /**
     * The model only accepts characters in its native token vocabulary. Replace punctuation with
     * pauses, read digits individually instead of dropping quantities; decline unhandled scripts.
     * Short, word-bounded chunks prevent slow synthesis of an entire answer before audio begins.
     */
    fun chunks(text: String, limit: Int = 24): List<String>? {
        val s = Normalizer.normalize(text, Normalizer.Form.NFC).lowercase(Locale.ROOT)
        val normalized = buildString {
            for ((index, c) in s.withIndex()) when {
                c in ALPHABET -> append(c)
                c in '0'..'9' -> append(' ').append(digits[c - '0']).append(' ')
                c == '%' -> append(" фоиз ")
                c == '.' && index > 0 && index < s.lastIndex && s[index - 1].isDigit() && s[index + 1].isDigit() -> append(" нуқта ")
                c == ',' && index > 0 && index < s.lastIndex && s[index - 1].isDigit() && s[index + 1].isDigit() -> append(" вергул ")
                c == '-' -> append(" тире ")
                c.isWhitespace() || c in ".,!?;:–—-«»\"'()[]{}" -> append(' ')
                else -> return null
            }
        }
        val words = normalized.trim().split(spaces).filter(String::isNotEmpty)
        if (words.isEmpty() || words.any { it.length > limit }) return null
        val result = mutableListOf<String>()
        val line = StringBuilder()
        for (w in words) {
            if (line.isNotEmpty() && line.length + w.length + 1 > limit) {
                result.add(line.toString())
                line.setLength(0)
            }
            if (line.isNotEmpty()) line.append(' ')
            line.append(w)
        }
        if (line.isNotEmpty()) result.add(line.toString())
        return result
    }
}

/** Require both conversation responsiveness and sustained faster-than-playback generation. */
internal object TajikSpeed {
    const val COLD_FIRST_AUDIO_MS = 2200L
    const val MAX_CHUNK_MS = 1200L
    const val MAX_RTF = 0.80
    fun warm(synthesisMs: Long, frames: Int, rate: Int): Boolean {
        if (frames <= 0 || rate <= 0 || synthesisMs !in 0..MAX_CHUNK_MS) return false
        return synthesisMs <= frames.toDouble() * 1000.0 / rate * MAX_RTF
    }
    fun cold(firstAudioMs: Long) = firstAudioMs in 0..COLD_FIRST_AUDIO_MS
}

package com.mobilerun.portal.assistant

import java.text.Normalizer
import java.util.Locale

/** Check the entire final utterance, never a partial transcript or substring. */
internal object WakePhrase {
    val aliases = listOf("miss minutes", "мисс минутка", "мисс минут")
    private val separators = Regex("[\\p{P}\\p{Z}\\s]+")
    fun matches(transcript: String?): Boolean {
        if (transcript.isNullOrBlank()) return false
        val plain = Normalizer.normalize(transcript, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        return plain.replace(separators, " ").trim() in aliases
    }
}

package com.mobilerun.portal.assistant

import java.text.Normalizer
import java.util.Locale

/** Check the entire final utterance, never a partial transcript or substring. */
internal object WakePhrase {
    val aliases = listOf("miss minutes", "мисс минутка", "мисс минут")
    private val separators = Regex("[\\p{P}\\p{Z}\\s]+")
    fun normalize(transcript: String?): String {
        if (transcript.isNullOrBlank()) return ""
        val plain = Normalizer.normalize(transcript, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        return plain.replace(separators, " ").trim()
    }
    fun matches(transcript: String?) = normalize(transcript) in aliases
}

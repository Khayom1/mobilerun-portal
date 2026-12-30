package com.mobilerun.portal.speech.stt

internal object DictationPolicy {
    const val MAX_AUTO_RTF = 0.5
    fun mayAutoSend(requested: Boolean, text: String, rtf: Double, sameSession: Boolean): Boolean =
        requested && sameSession && text.isNotBlank() && rtf.isFinite() && rtf >= 0 && rtf <= MAX_AUTO_RTF
}

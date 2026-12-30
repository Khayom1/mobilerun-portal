package com.mobilerun.portal.skydive

/** One reply can be shown at a time. Completion of an older reply cannot remove its replacement. */
internal class ReplyCaption {
    private var current: Long? = null

    fun show(id: Long) { current = id }
    fun isCurrent(id: Long) = current == id
    fun dismiss(id: Long? = null): Boolean {
        if (current == null || (id != null && current != id)) return false
        current = null
        return true
    }

    companion object {
        fun readingTimeout(length: Int): Long = (6_500L + 40L * length.coerceAtLeast(0)).coerceAtMost(20_000L)
        // Failsafe if a speech engine hangs. A normally completed or dropped reply is removed immediately.
        const val VOICE_TIMEOUT_MS = 120_000L
    }
}

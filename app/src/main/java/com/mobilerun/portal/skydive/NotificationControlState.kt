package com.mobilerun.portal.skydive

/** Explicit notification actions are idempotent, not a toggle that can reverse a newer UI state. */
internal enum class NotificationRecording { IDLE, STARTING, ACTIVE, STOPPING }
internal enum class NotificationControl { MUTE, UNMUTE, KEYBOARD, RECORD_START, RECORD_STOP, END }
internal data class NotificationControlState(
    val live: Boolean, val muted: Boolean, val recording: NotificationRecording,
) {
    val microphone: NotificationControl? get() = if (!live) null else
        if (muted) NotificationControl.UNMUTE else NotificationControl.MUTE
    val keyboard: NotificationControl? get() = if (live) NotificationControl.KEYBOARD else null
    val record: NotificationControl? get() = if (!live) null else when (recording) {
        NotificationRecording.IDLE -> NotificationControl.RECORD_START
        NotificationRecording.STARTING, NotificationRecording.ACTIVE -> NotificationControl.RECORD_STOP
        NotificationRecording.STOPPING -> null
    }
    val stop get() = NotificationControl.END
    companion object {
        fun accepts(token: String?, expected: String, started: Boolean, finished: Boolean): Boolean =
            started && !finished && token != null && token == expected
    }
}

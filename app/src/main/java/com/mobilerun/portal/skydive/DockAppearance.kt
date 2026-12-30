package com.mobilerun.portal.skydive

/** Dimensions in dp. Visible artwork can shrink independently of its at-least-48dp touch target. */
internal enum class DockSize(
    val visibleDp: Int, val targetDp: Int, val sideGapDp: Int,
    val padXDp: Int, val padYDp: Int,
) {
    COMPACT(34, 48, 0, 2, 1),
    STANDARD(46, 48, 2, 6, 5),
    LARGE(60, 62, 3, 7, 6);

    val widthDp: Int get() = 2 * padXDp + 4 * (targetDp + 2 * sideGapDp)
    val heightDp: Int get() = targetDp + 2 * padYDp

    companion object {
        fun decode(saved: String?) = entries.firstOrNull { it.name == saved } ?: STANDARD
    }
}

internal data class DockAppearance(val size: DockSize = DockSize.STANDARD, val opacity: Int = 100) {
    companion object {
        const val MIN_OPACITY = 40
        fun decode(size: String?, opacity: Int) =
            DockAppearance(DockSize.decode(size), opacity.coerceIn(MIN_OPACITY, 100))
    }
}

/** Display only. The worker owns the recording state and performs all capture operations. */
internal enum class DockRecordingState(val actionable: Boolean) {
    UNAVAILABLE(false), IDLE(true), STARTING(false), ACTIVE(true), STOPPING(false);

    companion object {
        fun of(available: Boolean, active: Boolean, busy: Boolean): DockRecordingState = when {
            !available -> UNAVAILABLE
            busy -> if (active) STOPPING else STARTING
            active -> ACTIVE
            else -> IDLE
        }
    }
}

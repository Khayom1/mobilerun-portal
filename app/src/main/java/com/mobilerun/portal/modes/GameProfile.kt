package com.mobilerun.portal.modes

/** A saved game scenario preference, not a claim of extra device input capability. */
internal data class GameProfile(val packageName: String, val appTitle: String, val desiredCursors: Int) {
    init {
        if (!packageName.matches(Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")) || packageName.length > 255
            || appTitle.isBlank() || appTitle.length > 140 || appTitle.any { it.isISOControl() }
            || desiredCursors !in 1..MAX_DESIRED_CURSORS) throw InvalidMode(ModeProblem.GAME)
    }

    /** Only the chosen package ID is sent; an untrusted app's display label stays on device. */
    fun promptContext(): String =
        "Game scenario selected. Target Android package: $packageName. " +
            "Desired pointer profiles: $desiredCursors. The actual device supports one active pointer with sequential commands only; " +
            "do not assume or simulate simultaneous input, hidden controls, multiple agents, or anti-cheat bypass.\n"

    companion object {
        const val MAX_DESIRED_CURSORS = 5
        const val ACTUAL_CURSORS = 1
    }
}

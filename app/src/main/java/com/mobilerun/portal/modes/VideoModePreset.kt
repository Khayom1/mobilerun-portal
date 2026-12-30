package com.mobilerun.portal.modes

import com.mobilerun.portal.assistant.WakePhrase

/** Optional personal filming preset. Its script is only bundled in a personal build.
 * Import exactly once, atomically with definitions; deletion and edits remain authoritative. */
internal object VideoModePreset {
    const val ID = "owner-video-v1"
    const val ASSET = "personal-mode-video.txt"

    fun install(book: ModeBook, script: String): ModeBook {
        if (ID in book.installedPresetIds || book.entries.size >= ModeBook.MAX_MODES) return book
        val occupied = book.entries.any {
            it.wake == "режим тикток видео" || it.wake == "тикток видео" || WakePhrase.normalize(it.name) == "тикток видео"
        }
        val next = if (occupied) book else book.save(null, "ТикТок видео", "режим тикток видео", script)
        return next.copy(installedPresetIds = next.installedPresetIds + ID)
    }
}

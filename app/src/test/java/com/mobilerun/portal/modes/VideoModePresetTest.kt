package com.mobilerun.portal.modes

import org.junit.Assert.*
import org.junit.Test

class VideoModePresetTest {
    private val script = "An optional filming role. Respond to meaning rather than literal keywords."
    @Test fun insertsOneEditableModeAndAcceptsExplicitActivation() {
        val before = ModeBook().save(null, "Study", "study", "Study only")
        val installed = VideoModePreset.install(before, script)
        val preset = installed.entries.last()
        assertEquals(before.entries, installed.entries.dropLast(1))
        assertNull(installed.active)
        assertEquals("ТикТок видео", preset.name)
        assertEquals(script, preset.instructions)
        assertEquals(setOf(VideoModePreset.ID), installed.installedPresetIds)
        for (command in listOf("режим тикток видео", "мисс минутка, режим тикток видео", "режим тик ток видео", "режими тикток видеоро фаъол кун", "включи режим тикток видео", "tiktok video mode", "режим видео", "video mode")) {
            assertEquals(command, ModeCommandRoute.Confirm(preset), ModeCommandRoute.resolve(command) { installed })
            assertEquals(command, preset, installed.match(command))
        }
        assertEquals(ModeCommandRoute.Ordinary, ModeCommandRoute.resolve("режим видео чист") { error("ordinary message read") })
        assertEquals(ModeCommandRoute.Ordinary, ModeCommandRoute.resolve("не режим видео") { error("ordinary message read") })
        assertFalse(installed.entries.first().prompt().contains(script))
    }

    @Test fun persistsMarkerEditsAndDeletionWithoutReseeding() {
        var bytes = ModeDocument.encode(ModeBook())
        var repository = ModeRepository({ ModeDocument.decode(bytes) }, { bytes = ModeDocument.encode(it) })
        val seeded = repository.update { VideoModePreset.install(it, script) }
        val mode = seeded.entries.single()
        assertEquals(seeded, ModeDocument.decode(bytes))
        repository.update { it.save(mode.id, mode.name, mode.wake, "Edited") }
        repository.clearRuntime()
        repository = ModeRepository({ ModeDocument.decode(bytes) }, { bytes = ModeDocument.encode(it) })
        assertEquals("Edited", repository.update { VideoModePreset.install(it, script) }.entries.single().instructions)
        repository.update { it.delete(mode.id) }
        repository = ModeRepository({ ModeDocument.decode(bytes) }, { bytes = ModeDocument.encode(it) })
        assertTrue(repository.update { VideoModePreset.install(it, script) }.entries.isEmpty())
        assertEquals(setOf(VideoModePreset.ID), repository.read().installedPresetIds)
    }

    @Test fun existingVideoModeIsNotReplacedAndFullBookNeverLosesModes() {
        val existing = ModeBook().save(null, "ТикТок видео", "my video", "My script")
        val kept = VideoModePreset.install(existing, script)
        assertEquals(existing.entries, kept.entries)
        var full = ModeBook()
        repeat(ModeBook.MAX_MODES) { full = full.save(null, "Mode $it", "mode $it", "Script $it") }
        assertEquals(full, VideoModePreset.install(full, script))
        val withSpace = full.delete(full.entries.last().id)
        assertEquals(ModeBook.MAX_MODES, VideoModePreset.install(withSpace, script).entries.size)
    }
}

package com.mobilerun.portal.modes

import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class LocalModeLifecycleTest {
    private fun profiles() = ModeBook().save(null, "Фалон", "тайёр шав", "Танҳо дарс")
        .save(null, "Study", "study time", "Study only")
    private fun repository(file: File) = ModeRepository(
        { if (file.exists()) ModeDocument.decode(file.readBytes()) else ModeBook() },
        { file.writeBytes(ModeDocument.encode(it)) }
    )

    @Test fun localVoiceAndKeyboardAcceptWholeInflectedCommands() {
        val b = profiles()
        val expected = b.entries.first()
        for (spoken in listOf("режими фалонро фаъол кун", "Мисс Минутка, режими Фалон-ро фаъол кун!",
            "режими тайёр шав ро фаъол кунед", "режими Фалон фаъол кун", "включи режим Фалон",
            "Активируй режим тайёр шав.", "activate Фалон mode", "switch to тайёр шав mode")) {
            assertEquals(spoken, expected, b.match(spoken))
            assertEquals(spoken, ModeCommandRoute.Confirm(expected), ModeCommandRoute.resolve(spoken) { b })
        }
        assertEquals(expected, b.match("Тайёр шав"))
        assertNull(b.match("Фалон")) // Bare names are not wake keys.
        val exact = b.save(null, "Games", "activate mode delta", "Game instructions")
        assertEquals("Games", exact.match("activate mode delta")?.name) // legacy full-phrase wake
    }

    @Test fun ordinaryMessagesNeverReadDiskAndNoFuzzyPrefixOrSubstringCanSwitch() {
        val b = profiles()
        for (text in listOf("Tell me about study mode", "don't activate Study mode", "тайёр шав",
            "режими фалон чист", "мо режими фалонро фаъол кунем?", "не включай режим Фалон",
            "activate", "miss minutes", "x".repeat(300))) {
            assertEquals(text, ModeCommandRoute.Ordinary, ModeCommandRoute.resolve(text) { error("should not read profiles") })
        }
        for (text in listOf("режими Фалоно фаъол кун", "включи режим Фалон и купи", "activate Stud mode")) {
            assertEquals(text, ModeCommandRoute.NotFound, ModeCommandRoute.resolve(text) { b })
            assertNull(b.match(text))
        }
        assertEquals(ModeCommandRoute.CannotRead, ModeCommandRoute.resolve("включи режим Фалон") { throw IOException() })
    }

    @Test fun ambiguousTitlesOrNameKeyCollisionsDoNotSwitch() {
        val b = profiles().save(null, "Фалон", "дигар", "Other")
        assertNull(b.match("режими фалонро фаъол кун"))
        assertEquals(b.entries.last(), b.match("режими дигарро фаъол кун"))
        val clash = profiles().save(null, "other", "фалон", "Other")
        assertNull(clash.match("режими фалонро фаъол кун"))
    }

    @Test fun definitionsSurviveEditingWithActiveSessionStopAndFullProcessRestart() {
        val dir = java.nio.file.Files.createTempDirectory("modes").toFile()
        val file = dir.resolve("assistant-modes-v1.json")
        try {
            val repo = repository(file)
            val a = repo.update { profiles() }.entries.first()
            repo.update { it.select(a.id) }
            val liveEdit = repo.update { it.save(null, "Бозӣ", "бозӣ", "Open the game") }
            assertEquals(a, liveEdit.active)
            assertEquals(a, repo.read().active)
            val game = liveEdit.entries.last()
            val edited = repo.update { it.save(game.id, game.name, game.wake, "New instructions") }.get(game.id)!!
            val beforeStop = file.readBytes()
            assertFalse(String(beforeStop).contains("selectedId"))
            repo.clearRuntime()
            assertArrayEquals(beforeStop, file.readBytes())
            assertNull(repo.read().active)
            assertEquals(edited, repo.read().get(game.id))
            val reopened = repository(file).read()
            assertNull(reopened.active)
            assertEquals(ModeCommandRoute.Confirm(edited), ModeCommandRoute.resolve("режими бозиро фаъол кун") { reopened })
            assertEquals(3, reopened.entries.size)
        } finally { file.delete(); dir.delete() }
    }

    @Test fun failedReadNeverOverwritesProfilesAndFailedWriteCannotAppearSuccessful() {
        var wrote = false
        val broken = ModeRepository({ throw IOException("unreadable") }, { wrote = true })
        try { broken.update { profiles() }; fail() } catch (_: IOException) {}
        assertFalse(wrote)
        val unchanged = ModeRepository({ profilesConstant }, { /* simulate a silently discarded write */ })
        try { unchanged.update { it.save(null, "extra", "extra", "test") }; fail() } catch (_: IOException) {}
        assertEquals(profilesConstant, unchanged.read())
    }

    private val profilesConstant = profiles()
}

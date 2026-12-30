package com.mobilerun.portal.modes

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GameProfileTest {
    @Test fun storesChosenGameWithDesiredCountButNoRuntimeOrInventory() {
        val game = GameProfile("com.example.game", "Racing", 5)
        val book = ModeBook().save(null, "Game", "drive", "Help me configure the race", game)
            .save(null, "Study", "study", "Only school work")
        val active = book.select(book.entries.first().id)
        val restored = ModeDocument.decode(ModeDocument.encode(active))
        assertEquals(game, restored.entries.first().game)
        assertNull(restored.active)
        assertNull(restored.entries.last().game)
        val prompt = book.entries.first().prompt()
        assertTrue(prompt.contains("com.example.game"))
        assertTrue(prompt.contains("Desired pointer profiles: 5"))
        assertTrue(prompt.contains("one active pointer with sequential commands"))
        assertTrue(prompt.contains("anti-cheat bypass"))
        assertFalse(prompt.contains("Only school work"))
        assertFalse(prompt.contains("Racing")) // app label is local display data only
        assertFalse(book.entries.last().prompt().contains("com.example.game"))
    }

    @Test fun decodesOldVersionWithoutGameFields() {
        val old = """{"schema":1,"entries":[{"id":"a","revision":"b","name":"Study","wake":"study","instructions":"Read"}]}"""
        val decoded = ModeDocument.decode(old.toByteArray())
        assertNull(decoded.entries.single().game)
        assertNull(decoded.active)
        assertFalse(JSONObject(ModeDocument.encode(decoded).toString(Charsets.UTF_8))
            .getJSONArray("entries").getJSONObject(0).has("game"))
    }

    @Test fun validatesDesiredRangeAndExplainsActualLimit() {
        assertEquals(1, GameProfile.ACTUAL_CURSORS)
        for (n in listOf(1, 5)) assertEquals(n, GameProfile("com.example.app", "App", n).desiredCursors)
        for (n in listOf(0, 6, -1)) {
            try { GameProfile("com.example.app", "App", n); fail("Expected range rejection") }
            catch (e: InvalidMode) { assertEquals(ModeProblem.GAME, e.problem) }
        }
        try { GameProfile("not a package", "App", 1); fail("Expected package rejection") }
        catch (e: InvalidMode) { assertEquals(ModeProblem.GAME, e.problem) }
    }

    @Test fun modePromptStaysWithinTypedInputLimitAtMaximumLengths() {
        val pkg = "a".repeat(127) + "." + "b".repeat(127)
        val game = GameProfile(pkg, "T".repeat(140), 5)
        val prompt = ModeBook().save(null, "N".repeat(80), "play", "I".repeat(7000), game).entries.single().prompt()
        assertTrue(prompt.length <= 8192)
    }
}

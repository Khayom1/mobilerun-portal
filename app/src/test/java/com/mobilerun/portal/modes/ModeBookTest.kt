package com.mobilerun.portal.modes

import org.junit.Assert.*
import org.junit.Test

class ModeBookTest {
    private fun book() = ModeBook().save(null, "Study", "study", "Ask about anatomy")
        .save(null, "Walk", "Гулять!", "Walking plan")

    @Test fun exactVoiceKeyAndPrefixes() {
        val modes = book()
        assertEquals("Study", modes.match("STUDY!")?.name)
        assertEquals("Study", modes.match("Miss Minutes, study.")?.name)
        assertEquals("Walk", modes.match("мисс минутка гулять")?.name)
        assertEquals("Walk", modes.match("мисс минут, гулять.")?.name)
        assertNull(modes.match("study later"))
        assertNull(modes.match("miss minutes"))
        assertNull(modes.match("don't study"))
    }

    @Test fun collisionsAndReservedAliases() {
        val modes = book()
        fun problem(wake: String): ModeProblem? =
            try { modes.save(null, "Other", wake, "Instructions"); null } catch (e: InvalidMode) { e.problem }
        assertEquals(ModeProblem.DUPLICATE, problem(" STUDY! "))
        assertEquals(ModeProblem.RESERVED, problem("Мисс минутка"))
        assertEquals(ModeProblem.RESERVED, problem("Miss Minutes study"))
        assertEquals(ModeProblem.WAKE, problem("!"))
    }

    @Test fun editDeleteSelectionAndReset() {
        val modes = book()
        val study = modes.entries.first()
        val selected = modes.select(study.id)
        assertEquals(study, selected.active)
        val other = modes.entries.last()
        assertEquals(other, selected.select(other.id).active)
        val changed = selected.save(study.id, "Homework", "study", "Another instruction")
        assertEquals("Homework", changed.active?.name)
        assertNotEquals(study.revision, changed.active?.revision)
        assertNull(changed.delete(study.id).active)
        val reset = changed.clearRuntime()
        assertNull(reset.active)
        assertEquals(changed.entries, reset.entries)
        assertEquals(other, reset.select(other.id).active)
    }

    @Test fun selectedPromptContainsOnlyOneDefinitionAndNormalSafety() {
        val modes = book().let { it.select(it.entries.first().id) }
        val prompt = modes.active!!.prompt()
        assertTrue(prompt.contains("Study"))
        assertTrue(prompt.contains("Ask about anatomy"))
        assertTrue(prompt.contains("safety and confirmation"))
        assertTrue(prompt.contains("only explicit startup actions"))
        assertTrue(prompt.contains("Otherwise wait"))
        assertFalse(prompt.contains("Walking plan"))
        assertFalse(prompt.contains("Walk"))
        assertFalse(prompt.contains(modes.active!!.id))
        assertTrue(prompt.length <= 8192)
    }
}

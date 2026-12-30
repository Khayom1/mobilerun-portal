package com.mobilerun.portal.modes

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ModeDocumentTest {
    @Test fun restartLoadsDefinitionsButNeverActiveContext() {
        val book = ModeBook().save(null, "Дарс", "дарс", "Саволи анатомия")
            .save(null, "Home", "home", "Only household tasks")
        val activated = book.select(book.entries.first().id)
        val serialized = ModeDocument.encode(activated)
        assertEquals(setOf("schema", "entries"), JSONObject(serialized.toString(Charsets.UTF_8)).keys().asSequence().toSet())
        val restarted = ModeDocument.decode(serialized)
        assertEquals(book.entries, restarted.entries)
        assertNull(restarted.active)
    }

    @Test fun oldSelectionPropertyNeverRestored() {
        val book = ModeBook().save(null, "Mode", "test", "Only current instructions")
        val serialized = JSONObject(ModeDocument.encode(book).toString(Charsets.UTF_8))
            .put("selectedId", book.entries.single().id).put("runtimeTranscript", "Do not restore")
        assertNull(ModeDocument.decode(serialized.toString().toByteArray()).active)
    }
}

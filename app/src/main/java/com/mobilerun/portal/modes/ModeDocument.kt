package com.mobilerun.portal.modes

import org.json.JSONArray
import org.json.JSONObject

/** Static modes only; selection, session IDs, wake recordings and transcripts are not serialized. */
internal object ModeDocument {
    fun encode(book: ModeBook): ByteArray {
        val entries = JSONArray()
        book.entries.forEach { entry ->
            entries.put(JSONObject().put("id", entry.id).put("revision", entry.revision)
                .put("name", entry.name).put("wake", entry.wake).put("instructions", entry.instructions))
        }
        return JSONObject().put("schema", 1).put("entries", entries).toString().toByteArray(Charsets.UTF_8)
    }

    fun decode(raw: ByteArray): ModeBook {
        require(raw.size <= 1_000_000)
        val root = JSONObject(raw.toString(Charsets.UTF_8))
        require(root.getInt("schema") == 1)
        val array = root.getJSONArray("entries")
        require(array.length() <= ModeBook.MAX_MODES)
        val entries = (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            AssistantMode(o.getString("id"), o.getString("revision"), o.getString("name"),
                o.getString("wake"), o.getString("instructions"))
        }
        require(entries.distinctBy { it.id }.size == entries.size && entries.distinctBy { it.wake }.size == entries.size)
        return ModeBook(entries)
    }
}

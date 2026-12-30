package com.mobilerun.portal.modes

import org.json.JSONArray
import org.json.JSONObject

/** Static modes only; selection, session IDs, wake recordings and transcripts are not serialized. */
internal object ModeDocument {
    fun encode(book: ModeBook): ByteArray {
        val entries = JSONArray()
        book.entries.forEach { entry ->
            val item = JSONObject().put("id", entry.id).put("revision", entry.revision)
                .put("name", entry.name).put("wake", entry.wake).put("instructions", entry.instructions)
            entry.game?.let { game ->
                item.put("game", JSONObject().put("package", game.packageName)
                    .put("title", game.appTitle).put("desiredCursors", game.desiredCursors))
            }
            entries.put(item)
        }
        val root = JSONObject().put("schema", 1).put("entries", entries)
        if (book.installedPresetIds.isNotEmpty()) root.put("installedPresets", JSONArray(book.installedPresetIds.sorted()))
        return root.toString().toByteArray(Charsets.UTF_8)
    }

    fun decode(raw: ByteArray): ModeBook {
        require(raw.size <= 1_000_000)
        val root = JSONObject(raw.toString(Charsets.UTF_8))
        require(root.getInt("schema") == 1)
        val array = root.getJSONArray("entries")
        require(array.length() <= ModeBook.MAX_MODES)
        val entries = (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            val game = if (o.has("game")) o.getJSONObject("game").let {
                GameProfile(it.getString("package"), it.getString("title"), it.getInt("desiredCursors"))
            } else null
            AssistantMode(o.getString("id"), o.getString("revision"), o.getString("name"),
                o.getString("wake"), o.getString("instructions"), game)
        }
        require(entries.distinctBy { it.id }.size == entries.size && entries.distinctBy { it.wake }.size == entries.size)
        val presets = root.optJSONArray("installedPresets")?.let { array ->
            require(array.length() <= 32)
            (0 until array.length()).map { array.getString(it) }.toSet()
        } ?: emptySet()
        return ModeBook(entries, installedPresetIds = presets)
    }
}

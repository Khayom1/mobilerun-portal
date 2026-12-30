package com.mobilerun.portal.modes

import java.io.IOException

/** Per-process selection plus app-private, versioned definitions. No active data is written.
 * All access is serialized by ModeStore. The disk is authoritative even after a save. */
internal class ModeRepository(private val load: () -> ModeBook, private val persist: (ModeBook) -> Unit) {
    private var selected: String? = null
    fun read(): ModeBook {
        val stored = load()
        selected = selected?.takeIf { stored.get(it) != null }
        return stored.select(selected)
    }

    fun update(change: (ModeBook) -> ModeBook): ModeBook {
        val before = read() // Never replace a failed read with a fresh, empty list.
        val next = change(before)
        if (next.clearRuntime() != before.clearRuntime()) {
            persist(next.clearRuntime())
            if (load().clearRuntime() != next.clearRuntime()) throw IOException("Could not verify saved definitions")
        }
        selected = next.selectedId
        return next
    }

    fun clearRuntime() { selected = null }
}

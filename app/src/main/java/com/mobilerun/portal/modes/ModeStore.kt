package com.mobilerun.portal.modes

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException

/** App-private, excluded from Android Auto Backup and transfers; no server or transcript data. */
internal object ModeStore {
    private val lock = Any()
    // Volatile per-process selection; never serialize active IDs or conversations.
    private var activeId: String? = null
    private fun storage(context: Context) = AtomicFile(File(context.noBackupFilesDir, "assistant-modes-v1.json"))

    fun read(context: Context): ModeBook = synchronized(lock) { readFile(storage(context)).select(activeId) }

    fun update(context: Context, change: (ModeBook) -> ModeBook): ModeBook = synchronized(lock) {
        val file = storage(context)
        val before = readFile(file).select(activeId)
        val updated = change(before)
        if (before.entries == updated.entries) {
            activeId = updated.selectedId
            return@synchronized updated
        }
        val json = ModeDocument.encode(updated)
        val output = file.startWrite()
        try {
            output.write(json)
            file.finishWrite(output)
        } catch (e: Exception) {
            file.failWrite(output)
            throw e
        }
        activeId = updated.selectedId
        updated
    }

    fun clearRuntime() = synchronized(lock) {
        activeId = null
        ModeLaunchRequest.clear()
    }

    private fun readFile(file: AtomicFile): ModeBook {
        val raw = try { file.readFully() } catch (e: FileNotFoundException) {
            if (file.baseFile.exists()) throw e
            return ModeBook()
        }
        return ModeDocument.decode(raw)
    }
}

package com.mobilerun.portal.modes

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException

/** Static definitions stay in app-private storage, excluded from Android backup and transfers. */
internal object ModeStore {
    private var current: ModeRepository? = null
    private fun repository(context: Context): ModeRepository {
        current?.let { return it }
        val file = AtomicFile(File(context.noBackupFilesDir, "assistant-modes-v1.json"))
        return ModeRepository({ readFile(file) }, { book ->
            val json = ModeDocument.encode(book)
            val output = file.startWrite()
            try {
                output.write(json)
                file.finishWrite(output)
            } catch (e: Exception) {
                file.failWrite(output)
                throw e
            }
        }).also { current = it }
    }

    @Synchronized fun read(context: Context) = repository(context).read()
    @Synchronized fun update(context: Context, change: (ModeBook) -> ModeBook) = repository(context).update(change)
    @Synchronized fun clearRuntime() {
        current?.clearRuntime()
        ModeLaunchRequest.clear()
    }

    private fun readFile(file: AtomicFile): ModeBook {
        val raw = try { file.readFully() } catch (e: FileNotFoundException) {
            if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()) throw e
            return ModeBook()
        }
        return ModeDocument.decode(raw)
    }
}

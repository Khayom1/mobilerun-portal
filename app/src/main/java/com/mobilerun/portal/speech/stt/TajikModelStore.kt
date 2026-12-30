package com.mobilerun.portal.speech.stt

import android.content.Context
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request

internal class SttCancellation {
    @Volatile var cancelled = false
        private set
    @Volatile private var currentCall: Call? = null

    fun bind(call: Call) { currentCall = call; if (cancelled) call.cancel() }
    fun unbind() { currentCall = null }
    fun check() { if (cancelled) throw IOException("Cancelled") }
    fun cancel() { cancelled = true; currentCall?.cancel() }
}

/** Only private model weights, never microphone recordings or transcripts. */
internal object TajikModelStore {
    private val installing = AtomicBoolean(false)
    private val client by lazy {
        OkHttpClient.Builder().followSslRedirects(false)
            .connectTimeout(25, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.MINUTES).build()
    }

    fun directory(context: Context) = File(context.noBackupFilesDir, "tajik-stt-${TajikModelSpec.REVISION}")
    fun ready(context: Context): Boolean = TajikModelSpec.sizesMatch(directory(context))

    /** Hash all files before native initialization. A model is never opened if incomplete or altered. */
    fun verifiedDirectory(context: Context): File {
        val dir = directory(context)
        check(TajikModelSpec.verify(dir)) { "Invalid model" }
        return dir
    }

    fun install(context: Context, cancellation: SttCancellation, onProgress: (Int) -> Unit) {
        check(installing.compareAndSet(false, true)) { "Another model installation is running" }
        val root = directory(context)
        val staging = File(context.noBackupFilesDir, ".tajik-stt-${UUID.randomUUID()}")
        try {
            cancellation.check()
            if (TajikModelSpec.verify(root)) { onProgress(100); return }
            if (context.noBackupFilesDir.usableSpace < TajikModelSpec.TOTAL_BYTES + 16 * 1024 * 1024) {
                throw IOException("Insufficient space")
            }
            check(staging.mkdir())
            var total = 0L
            var lastProgress = -1
            for (asset in TajikModelSpec.files) {
                cancellation.check()
                val call = client.newCall(Request.Builder().url(asset.url).get().build())
                cancellation.bind(call)
                try {
                    call.execute().use { response ->
                        check(response.isSuccessful && response.request.url.isHttps)
                        val body = response.body ?: throw IOException("Empty model response")
                        val length = body.contentLength()
                        check(length < 0 || length == asset.bytes)
                        val digest = MessageDigest.getInstance("SHA-256")
                        var received = 0L
                        body.byteStream().buffered().use { input ->
                            File(staging, asset.name).outputStream().buffered().use { output ->
                                val buffer = ByteArray(128 * 1024)
                                while (true) {
                                    cancellation.check()
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    received += count
                                    check(received <= asset.bytes)
                                    digest.update(buffer, 0, count)
                                    output.write(buffer, 0, count)
                                    val percent = (((total + received) * 100) / TajikModelSpec.TOTAL_BYTES).toInt()
                                    if (percent != lastProgress) { lastProgress = percent; onProgress(percent.coerceAtMost(99)) }
                                }
                            }
                        }
                        val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
                        check(received == asset.bytes && hash == asset.sha256)
                    }
                } finally { cancellation.unbind() }
                total += asset.bytes
            }
            cancellation.check()
            check(total == TajikModelSpec.TOTAL_BYTES && TajikModelSpec.sizesMatch(staging))
            // The staging directory is never recognized as installed. Publish only all verified assets.
            if (root.exists()) check(root.deleteRecursively())
            check(staging.renameTo(root))
            onProgress(100)
        } finally {
            staging.deleteRecursively()
            installing.set(false)
        }
    }

    fun remove(context: Context): Boolean {
        if (!installing.compareAndSet(false, true)) return false
        return try { val dir = directory(context); !dir.exists() || dir.deleteRecursively() }
        finally { installing.set(false) }
    }
}

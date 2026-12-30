package com.mobilerun.portal.speech.tts

import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import android.os.Process
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Explicit-download only. These derived Meta weights are CC BY-NC 4.0, personal/noncommercial use. */
internal object TajikVoiceAssets {
    private const val REVISION = "4f49fc254f11ddb0e35fbf25b6e48b04463a6779"
    private const val BASE = "https://huggingface.co/willwade/mms-tts-multilingual-models-onnx/resolve/$REVISION/tgk"
    private const val PREF = "optional_tajik_tts"
    private const val ENABLED = "speed_verified_$REVISION"
    private data class Part(val name: String, val bytes: Long, val sha: String)
    private val parts = listOf(
        Part("model.onnx", 114019332L, "45cc7aecb4b7dae96a8ace8a72e09b00eaf311e2f1bb69f44da7013eb275cfeb"),
        Part("tokens.txt", 449L, "16f3918b85b7ba3c9346dd0934acc415697ed22dcc9d7793dc80034b2f8abf0d"),
    )
    private val fetching = AtomicBoolean(false)
    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(300, TimeUnit.SECONDS).build()
    }

    fun supported() = Build.SUPPORTED_64_BIT_ABIS.contains("arm64-v8a") && Process.is64Bit()
    private fun folder(context: Context) = File(context.noBackupFilesDir, "tajik-tts/$REVISION")
    fun model(context: Context) = File(folder(context), "model.onnx")
    fun tokens(context: Context) = File(folder(context), "tokens.txt")
    fun ready(context: Context) = parts.all { File(folder(context), it.name).length() == it.bytes }
    fun enabled(context: Context) = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(ENABLED, false)
    fun enable(context: Context, allowed: Boolean) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean(ENABLED, allowed).apply()
    }

    class Download {
        @Volatile private var canceled = false
        @Volatile private var call: Call? = null
        fun cancel() { canceled = true; call?.cancel() }
        fun check() { if (canceled) throw IOException("Canceled") }

        /** Blocking, worker only. Files are atomically installed after strict size + digest checks. */
        fun fetch(context: Context) {
            check()
            if (!fetching.compareAndSet(false, true)) throw IOException("Download in progress")
            try {
                val dir = folder(context)
                if (!dir.exists() && !dir.mkdirs()) throw IOException("Storage")
                for (part in parts) {
                    check()
                    val target = File(dir, part.name)
                    if (verified(target, part)) continue
                    val unmetered = context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == false
                    if (!unmetered) throw IOException("Wi-Fi required")
                    val tmp = File(dir, part.name + ".partial")
                    val digest = MessageDigest.getInstance("SHA-256")
                    try {
                        val request = http.newCall(Request.Builder().url("$BASE/${part.name}").build())
                        call = request
                        request.execute().use { response ->
                            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                            val body = response.body ?: throw IOException("No file")
                            body.byteStream().use { source ->
                                tmp.outputStream().use { out ->
                                    val buf = ByteArray(64 * 1024)
                                    var total = 0L
                                    while (true) {
                                        check()
                                        if (context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered != false) {
                                            throw IOException("Wi-Fi required")
                                        }
                                        val count = source.read(buf)
                                        if (count < 0) break
                                        total += count
                                        if (total > part.bytes) throw IOException("Size")
                                        digest.update(buf, 0, count)
                                        out.write(buf, 0, count)
                                    }
                                    if (total != part.bytes) throw IOException("Size")
                                }
                            }
                        }
                        check()
                        if (hex(digest.digest()) != part.sha) throw IOException("Digest")
                        if (!tmp.renameTo(target)) throw IOException("Storage")
                    } finally {
                        call = null
                        tmp.delete()
                    }
                }
            } finally {
                fetching.set(false)
            }
        }

        private fun verified(file: File, part: Part): Boolean {
            if (file.length() != part.bytes) return false
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    check()
                    val count = input.read(buf)
                    if (count < 0) break
                    digest.update(buf, 0, count)
                }
            }
            return hex(digest.digest()) == part.sha
        }
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
}

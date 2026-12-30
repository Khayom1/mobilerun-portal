package com.mobilerun.portal.speech.stt

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** Exact open-license model release, never an inference API or mutable main-branch download. */
internal object TajikModelSpec {
    const val REVISION = "62d1f16560d27d0d1b303c7665680cd6f0781259"
    const val TOTAL_BYTES = 73_234_117L
    private const val BASE_URL = "https://huggingface.co/krut42/voice-zipformer-tg-int8/resolve/$REVISION/"
    data class Asset(val name: String, val bytes: Long, val sha256: String) {
        val url get() = BASE_URL + name
        fun verify(file: File): Boolean = file.isFile && file.length() == bytes &&
            file.inputStream().buffered().use { TajikModelSpec.sha256(it) } == sha256
    }

    val files = listOf(
        Asset("encoder.int8.onnx", 70_876_558L, "92237a6a51df09a71733e66d25340827ad0a8cba6c3eb6a21ae3b46e77412851"),
        Asset("decoder.onnx", 2_093_080L, "8f0165818d7987052fb1a4396a7523210ac96563fb020e0e6e75aaa2f088475f"),
        Asset("joiner.int8.onnx", 259_417L, "8a1733b55206775755bc70cee1fb3d9d0a61402042969a0f3d531c9e72b227e8"),
        Asset("tokens.txt", 5_062L, "1d1c975c225b0f5a994e382d8967e1813d56942651608556283c5aab1f07959f"),
    )

    fun sizesMatch(dir: File): Boolean = dir.isDirectory &&
        files.all { File(dir, it.name).let { f -> f.isFile && f.length() == it.bytes } }

    fun verify(dir: File): Boolean = sizesMatch(dir) && files.all { it.verify(File(dir, it.name)) }

    fun sha256(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val block = ByteArray(128 * 1024)
        while (true) {
            val n = input.read(block)
            if (n < 0) break
            digest.update(block, 0, n)
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }
}

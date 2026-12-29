package com.heihun.pixivplus.core.imagetranslate

import android.os.Build
import java.io.File
import java.net.URL
import java.nio.file.Files
import javax.net.ssl.HttpsURLConnection

internal object NarModels {
    const val REVISION = "573f07297d851cb4d192ebb0d35180a33536c142"
    const val MAX_BYTES = 31_398_070L + 48_538L
    private val x86 = Build.SUPPORTED_ABIS?.firstOrNull()?.startsWith("x86") == true
    val graph = if (x86) JapaneseModels.Model("onnx/manga_ocr_nar_small_distil_int8_u8u8.onnx", 31398070,
        "f6e02a8623c4ce8adeea09354b8782790f7893ddc772d2f5da6f324e102dcbad", "nar/model.onnx")
    else JapaneseModels.Model("onnx/manga_ocr_nar_small_distil_int8_u8s8.onnx", 31397540,
        "9922ea6e35e646c313dc0280d2fe177fc2e602f7a5dde4ab01a93b69deba127b", "nar/model.onnx")
    val vocab = JapaneseModels.Model("nar_vocabulary_6817.json", 48538,
        "9f1059427b54216c869dbf1244157f86bef74b1a0061c46a6001402c6f0c1dbf", "nar/vocab.json")
    val pack = OnnxPack("muscgab/manga-ocr-nar-small-distil", REVISION, listOf(vocab, graph))
    init { check(vocab.size + graph.size <= MAX_BYTES) }
    fun ready(root: File) = pack.ready(root)
    fun present(root: File) = pack.present(root)
    fun verify(root: File) = pack.verify(root)
    fun remove(root: File) = pack.remove(root)
}

internal class OnnxPack(private val repo: String, private val revision: String,
                        private val files: List<JapaneseModels.Model>) {
    fun ready(root: File) = files.all { it.file(root).length() == it.size }
    fun present(root: File) = files.any { it.file(root).exists() || File(it.file(root).path + ".part").exists() }
    fun verify(root: File) = ready(root) && files.all { it.file(root).inputStream().use(JapaneseModels::hash) == it.digest }

    @Synchronized fun remove(root: File) {
        files.forEach {
            OnnxSessions.invalidate(it.file(root))
            Files.deleteIfExists(it.file(root).toPath())
            Files.deleteIfExists(File(it.file(root).path + ".part").toPath())
        }
    }

    @Synchronized fun download(root: File, progress: (Int) -> Unit) {
        var done = 0L
        val total = files.sumOf { it.size }
        for (file in files) {
            progress((done * 100 / total).toInt())
            val url = URL("https://huggingface.co/$repo/resolve/$revision/${file.name}")
            val conn = url.openConnection() as HttpsURLConnection
            try {
                conn.connectTimeout = 15000
                conn.readTimeout = 30000
                conn.instanceFollowRedirects = true
                check(conn.responseCode == 200 && conn.url.protocol == "https")
                conn.inputStream.use { input ->
                    JapaneseModels.install(root, file, input) { progress(((done + it) * 100 / total).toInt()) }
                }
                done += file.size
            } finally { conn.disconnect() }
        }
    }
}

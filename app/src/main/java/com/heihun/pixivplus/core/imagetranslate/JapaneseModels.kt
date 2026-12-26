package com.heihun.pixivplus.core.imagetranslate

import java.io.File
import java.io.InputStream
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

internal object JapaneseModels {
    data class Model(val name: String, val size: Long, val digest: String) {
        fun file(root: File) = File(root, "tessdata/$name.traineddata")
    }

    private val models = listOf(
        Model("jpn", 2471260, "1f5de9236d2e85f5fdf4b3c500f2d4926f8d9449f28f5394472d9e8d83b91b4d"),
        Model("jpn_vert", 3037480, "bf1e2640954691797e2dc14f38533e601b59ee37958698ae0f0b81dc6f09c71b")
    )

    fun ready(root: File) = models.all { it.file(root).length() == it.size }

    fun verify(root: File) = ready(root) && models.all { model ->
        model.file(root).inputStream().use { hash(it) == model.digest }
    }

    private fun hash(input: InputStream): String {
        val sha = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(32768)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            sha.update(buffer, 0, n)
        }
        return sha.digest().joinToString("") { "%02x".format(it) }
    }

    @Synchronized fun remove(root: File) {
        models.forEach { Files.deleteIfExists(it.file(root).toPath()) }
    }

    // Only called by the explicit settings action. Never fetch from the recognition path.
    @Synchronized fun download(root: File, progress: (Int) -> Unit) {
        val total = models.sumOf { it.size }
        var done = 0L
        for (model in models) {
            progress((done * 100 / total).toInt())
            val url = URL("https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/4.1.0/${model.name}.traineddata")
            val connection = url.openConnection() as HttpsURLConnection
            try {
                connection.connectTimeout = 15000
                connection.readTimeout = 20000
                connection.instanceFollowRedirects = false
                check(connection.responseCode == 200)
                connection.inputStream.use { input ->
                    install(root, model, input) { bytes ->
                        progress(((done + bytes) * 100 / total).toInt())
                    }
                }
                done += model.size
            } finally { connection.disconnect() }
        }
    }

    internal fun install(root: File, model: Model, input: InputStream, progress: (Long) -> Unit) {
        val target = model.file(root)
        target.parentFile!!.mkdirs()
        val part = File(target.path + ".part")
        try {
            part.outputStream().use { output ->
                val buffer = ByteArray(32768)
                var count = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    count += n
                    check(count <= model.size)
                    progress(count)
                    output.write(buffer, 0, n)
                }
                check(count == model.size)
            }
            check(part.inputStream().use(::hash) == model.digest)
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { part.delete() }
    }
}

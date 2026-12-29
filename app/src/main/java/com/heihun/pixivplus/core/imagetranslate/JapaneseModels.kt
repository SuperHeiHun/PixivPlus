package com.heihun.pixivplus.core.imagetranslate

import java.io.File
import java.io.InputStream
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

internal object JapaneseModels {
    data class Model(val name: String, val size: Long, val digest: String, val path: String = "tessdata/$name.traineddata") {
        fun file(root: File) = File(root, path)
    }

    private val legacy = listOf(
        Model("jpn", 2471260, "1f5de9236d2e85f5fdf4b3c500f2d4926f8d9449f28f5394472d9e8d83b91b4d"),
        Model("jpn_vert", 3037480, "bf1e2640954691797e2dc14f38533e601b59ee37958698ae0f0b81dc6f09c71b")
    )

    private val models = listOf(
        Model("jpn", 14330109, "36bdf9ac823f5911e624c30d0553e890b8abc7c31a65b3ef14da943658c40b79"),
        Model("jpn_vert", 14330809, "1258be6eb2a9851f18043234ad18cca13ed32690bfff62b335c898bbea371548")
    )
    const val BEST = "tessdata_best:4.1.0"
    const val FAST = "tessdata_fast:4.1.0"
    val downloadBytes = models.sumOf { it.size }
    // Downloads are serialized: all installed packs + the largest single staged file.
    // Interrupted stages are included by ModelStorage's live check before each write.
    val peakBytes = downloadBytes + legacy.sumOf { it.size } + NarModels.MAX_BYTES +
        PaddleDetector.BYTES + MangaDetector.BYTES * 2
    init { check(peakBytes <= 200L * 1024 * 1024) }

    fun directory(root: File, version: String) = if (version == BEST) File(root, "best") else root

    fun version(root: File): String? = when {
        models.all { it.file(directory(root, BEST)).length() == it.size } -> BEST
        legacy.all { it.file(root).length() == it.size } -> FAST
        else -> null
    }

    fun ready(root: File) = version(root) != null

    private fun pair(version: String) = when (version) {
        BEST -> models
        FAST -> legacy
        else -> error("Unknown OCR version")
    }

    fun ready(root: File, version: String) = pair(version).all { it.file(directory(root, version)).length() == it.size }

    fun hasFiles(root: File, version: String) = pair(version).any {
        val file = it.file(directory(root, version))
        file.exists() || File(file.path + ".part").exists()
    }

    fun verify(root: File, version: String? = version(root)): Boolean {
        val pair = when (version) { BEST -> models; FAST -> legacy; else -> return false }
        return pair.all { model ->
            val file = model.file(directory(root, version))
            file.length() == model.size && file.inputStream().use { hash(it) == model.digest }
        }
    }

    internal fun hash(input: InputStream): String {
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
        clearFiles(root)
        clearFiles(directory(root, BEST))
    }

    @Synchronized fun remove(root: File, version: String) {
        require(version == FAST || version == BEST)
        clearFiles(directory(root, version))
    }

    private fun clearFiles(dir: File) {
        models.forEach {
            val target = it.file(dir)
            OnnxSessions.invalidate(target)
            Files.deleteIfExists(target.toPath())
            Files.deleteIfExists(File(target.path + ".part").toPath())
        }
    }

    // Only called by the explicit settings action. Never fetch from the recognition path.
    @Synchronized fun download(root: File, version: String, progress: (Int) -> Unit) {
        val selected = pair(version)
        val total = selected.sumOf { it.size }
        val destination = directory(root, version)
        var done = 0L
        for (model in selected) {
            progress((done * 100 / total).toInt())
            val url = URL("https://raw.githubusercontent.com/tesseract-ocr/${version.replace(':', '/')}/${model.name}.traineddata")
            val connection = url.openConnection() as HttpsURLConnection
            try {
                connection.connectTimeout = 15000
                connection.readTimeout = 20000
                connection.instanceFollowRedirects = false
                check(connection.responseCode == 200)
                connection.inputStream.use { input ->
                    install(destination, model, input, root) { bytes ->
                        progress(((done + bytes) * 100 / total).toInt())
                    }
                }
                done += model.size
            } finally { connection.disconnect() }
        }
        check(verify(root, version))
    }

    internal fun install(root: File, model: Model, input: InputStream, budgetRoot: File = root,
                         progress: (Long) -> Unit) = synchronized(ModelStorage.lock) {
        val target = model.file(root)
        target.parentFile!!.mkdirs()
        val part = File(target.path + ".part")
        ModelStorage.requireSpace(budgetRoot, part, model.size)
        OnnxSessions.invalidate(target)
        try {
            part.outputStream().use { output ->
                val buffer = ByteArray(32768)
                var count = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    count += n
                    check(count <= model.size)
                    ModelStorage.requireSpace(budgetRoot, part, count)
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

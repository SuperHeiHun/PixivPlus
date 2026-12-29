package com.heihun.pixivplus.core.imagetranslate

import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import javax.net.ssl.HttpsURLConnection

internal data class RuntimeFile(val entry: String, val bytes: Long, val sha256: String) {
    val name get() = entry.substringAfterLast('/')
}

internal data class RuntimeArchive(val id: String, val url: String, val bytes: Long, val sha256: String,
                                   val files: Map<String, List<RuntimeFile>>) {
    fun directory(root: File, abi: String) = File(root, "runtime/$abi/$id")
    fun ready(root: File, abi: String): Boolean {
        val expected = files[abi] ?: return false
        val dir = directory(root, abi)
        return runCatching { File(dir, ".complete").let { it.isFile && it.length() == 64L && it.readText() == sha256 } &&
            expected.all { File(dir, it.name).let { f -> f.isFile && f.length() == it.bytes } }
        }.getOrDefault(false)
    }

    fun download(root: File, abi: String, progress: (Int) -> Unit) {
        require(abi in files)
        val connection = URL(url).openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15000
            connection.readTimeout = 20000
            check(connection.responseCode == 200)
            check(connection.contentLengthLong == -1L || connection.contentLengthLong == bytes)
            connection.inputStream.use { install(root, abi, it, progress) }
        } finally { connection.disconnect() }
    }

    fun present(root: File, abi: String): Boolean {
        val dir = directory(root, abi)
        return dir.exists() || dir.parentFile?.listFiles()?.any {
            it.name == "$id-backup" || it.name.startsWith("$id-stage-")
        } == true
    }

    /** No remote DEX or manifest is trusted. Only pinned native entries for one ABI are written. */
    fun install(root: File, abi: String, input: InputStream, progress: (Int) -> Unit) = synchronized(ModelStorage.lock) {
        val expected = requireNotNull(files[abi]).associateBy { it.entry }
        require(expected.isNotEmpty() && expected.size == files.getValue(abi).size)
        require(expected.keys.all { it.matches(Regex("jni/${Regex.escape(abi)}/lib[a-zA-Z0-9_]+\\.so")) })
        val destination = directory(root, abi)
        val parent = requireNotNull(destination.parentFile).apply { mkdirs() }
        val backup = File(parent, "$id-backup")
        if (!destination.exists() && backup.exists()) Files.move(backup.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
        parent.listFiles()?.filter { it.isDirectory && it.name.startsWith("$id-stage-") }?.forEach { check(it.deleteRecursively()) }
        val stage = Files.createTempDirectory(parent.toPath(), "$id-stage-").toFile()
        val digest = MessageDigest.getInstance("SHA-256")
        var received = 0L
        val counted = object : FilterInputStream(input) {
            override fun read(): Int = super.read().also { if (it >= 0) update(1) }
            override fun read(b: ByteArray, off: Int, len: Int): Int = `in`.read(b, off, len).also { if (it > 0) update(it) }
            private fun update(n: Int) {
                received += n
                check(received <= bytes)
                progress((received * 100 / bytes).toInt())
            }
        }
        try {
            val stream = DigestInputStream(counted, digest)
            val seen = mutableSetOf<String>()
            var expanded = 0L
            ZipInputStream(stream).use { zip ->
                val buffer = ByteArray(32768)
                while (true) {
                    val entry = zip.nextEntry ?: break
                    require(!entry.name.startsWith('/') && '\\' !in entry.name && entry.name.split('/').none { it == ".." })
                    val spec = expected[entry.name]
                    if (spec != null) check(seen.add(entry.name))
                    val file = spec?.let { File(stage, it.name) }
                    val sha = MessageDigest.getInstance("SHA-256")
                    var size = 0L
                    val output = file?.outputStream()
                    try {
                        while (true) {
                            val n = zip.read(buffer)
                            if (n < 0) break
                            expanded += n
                            check(expanded <= 180L * 1024 * 1024)
                            if (spec != null && file != null) {
                                size += n
                                check(size <= spec.bytes)
                                ModelStorage.requireSpace(root, file, size)
                                output!!.write(buffer, 0, n)
                                sha.update(buffer, 0, n)
                            }
                            progress((received * 100 / bytes).toInt())
                        }
                        output?.fd?.sync()
                    } finally { output?.close() }
                    if (spec != null && file != null) {
                        check(size == spec.bytes && hex(sha.digest()) == spec.sha256)
                        check(file.setReadable(true, true) && file.setExecutable(true, true) && file.setWritable(false, false))
                    }
                    zip.closeEntry()
                }
                // ZipInputStream stops at the central directory. Include the remaining archive in its pinned digest.
                while (stream.read(buffer) >= 0) { /* bounded by counted */ }
            }
            check(received == bytes && hex(digest.digest()) == sha256 && seen == expected.keys)
            val marker = File(stage, ".complete")
            ModelStorage.requireSpace(root, marker, 64)
            marker.writeText(sha256)
            progress(100) // Cancellation is checked before committing the new directory.
            // Recover an interrupted rename before replacing anything. Existing valid data is never downloaded over in place.
            if (!destination.exists() && backup.exists()) Files.move(backup.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
            if (backup.exists()) check(backup.deleteRecursively())
            if (destination.exists()) Files.move(destination.toPath(), backup.toPath(), StandardCopyOption.ATOMIC_MOVE)
            try {
                Files.move(stage.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } catch (t: Exception) {
                if (!destination.exists() && backup.exists()) Files.move(backup.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
                throw t
            }
            backup.deleteRecursively()
        } finally { stage.deleteRecursively() }
    }

    fun remove(root: File, abi: String) = synchronized(ModelStorage.lock) {
        val dir = directory(root, abi)
        check(!dir.exists() || dir.deleteRecursively())
        dir.parentFile?.listFiles()?.filter { it.name == "$id-backup" || it.name.startsWith("$id-stage-") }
            ?.forEach { check(it.deleteRecursively()) }
    }

    companion object {
        fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
        fun hash(file: File): String = file.inputStream().use { input ->
            val sha = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(32768)
            while (true) { val n = input.read(buffer); if (n < 0) break; sha.update(buffer, 0, n) }
            hex(sha.digest())
        }
    }
}

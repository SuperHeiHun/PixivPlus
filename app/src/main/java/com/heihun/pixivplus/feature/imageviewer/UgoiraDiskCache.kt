package com.heihun.pixivplus.feature.imageviewer

import java.io.File
import java.util.Properties

/** Private, bounded frame cache. Metadata is committed last; incomplete entries are never reused. */
internal class UgoiraDiskCache(private val root: File) {
    companion object {
        const val MAX_ENTRY = 64L * 1024 * 1024
        const val MAX_TOTAL = 256L * 1024 * 1024
        fun minutes(value: String): String = (value.trim().toLongOrNull() ?: 30L).coerceIn(1, 10080).toString()
        fun fresh(saved: Long, now: Long, minutes: String): Boolean =
            saved > 0 && now >= saved && now - saved < minutes(minutes).toLong() * 60_000
    }

    @Synchronized fun restore(id: Long, url: String, count: Int, duration: String, write: (Int, ByteArray) -> Unit): Boolean {
        prune(duration)
        val dir = File(root, id.toString())
        return try {
            val meta = Properties().apply { File(dir, "complete").inputStream().use { load(it) } }
            if (meta.getProperty("url") != url || meta.getProperty("count")?.toIntOrNull() != count ||
                !fresh(meta.getProperty("saved")?.toLongOrNull() ?: 0, System.currentTimeMillis(), duration)) return false
            if (count !in 1..10000) return false
            val files = (0 until count).map { File(dir, "$it.frame") }
            if (files.any { !it.isFile || it.length() !in 1..MAX_ENTRY } || files.sumOf { it.length() } > MAX_ENTRY) return false
            files.forEachIndexed { i, file -> write(i, file.readBytes()) }
            true
        } catch (_: Exception) { false }
    }

    @Synchronized fun save(id: Long, url: String, count: Int, duration: String, frame: (Int) -> File) {
        if (id <= 0 || count !in 1..10000) return
        root.mkdirs()
        prune(duration)
        val sources = (0 until count).map(frame)
        if (sources.any { !it.isFile || it.length() !in 1..MAX_ENTRY } || sources.sumOf { it.length() } > MAX_ENTRY) return
        val dir = File(root, id.toString())
        dir.deleteRecursively() // Only this module-owned entry.
        try {
            check(dir.mkdirs())
            sources.forEachIndexed { i, source -> source.copyTo(File(dir, "$i.frame")) }
            val meta = Properties().apply {
                setProperty("url", url); setProperty("count", count.toString())
                setProperty("saved", System.currentTimeMillis().toString())
            }
            File(dir, "complete").outputStream().use { meta.store(it, null) }
            prune(duration)
        } catch (e: Exception) { dir.deleteRecursively(); throw e }
    }

    private fun prune(duration: String) {
        val entries = root.listFiles()?.filter { it.isDirectory && it.name.toLongOrNull() != null } ?: return
        val now = System.currentTimeMillis()
        entries.filter { !fresh(File(it, "complete").lastModified(), now, duration) }.forEach { it.deleteRecursively() }
        val remaining = entries.filter { it.exists() }.sortedBy { File(it, "complete").lastModified() }
        val sizes = remaining.associateWith { dir -> dir.listFiles()?.sumOf { it.length() } ?: 0L }
        var total = sizes.values.sum()
        for (dir in remaining) {
            if (total <= MAX_TOTAL) break
            if (dir.deleteRecursively()) total -= sizes.getValue(dir)
        }
    }
}

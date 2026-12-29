package com.heihun.pixivplus.core.imagetranslate

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import com.heihun.pixivplus.core.task.TaskExecution
import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Private, disposable cache. File names never contain URLs, dialogue or provider credentials. */
internal class MangaCache(private val dir: File) {
    companion object {
        const val DIRECTORY = "pixivplus-manga"
        fun <T> withCacheLock(action: () -> T) = synchronized(lock, action)
        const val TTL = 7L * 24 * 60 * 60 * 1000
        const val LIMIT = 256L * 1024 * 1024
        private val lock = Any()
        /** Refresh only the requested derived entry; never delete OCR or unrelated pages. */
        fun <T> reuse(refresh: Boolean, read: () -> T?): T? = if (refresh) null else read()
        fun key(vararg fields: String): String {
            val bytes = fields.joinToString("") { "${it.length}:$it" }.toByteArray()
            return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        }
    }

    fun clear() = synchronized(lock) { !dir.exists() || dir.deleteRecursively() }

    fun trim(now: Long = System.currentTimeMillis(), limit: Long = LIMIT) = synchronized(lock) {
        var used = 0L
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.forEach { file ->
            if (file.extension == "part" || now - file.lastModified() !in 0 until TTL || used + file.length() > limit)
                file.delete() else used += file.length()
        }
    }

    private fun <T> read(key: String, decode: (DataInputStream) -> T): T? = synchronized(lock) {
        val file = File(dir, key)
        if (!file.isFile) return null
        if (System.currentTimeMillis() - file.lastModified() !in 0 until TTL || file.length() !in 1..20000000L) {
            file.delete(); return null
        }
        try { file.inputStream().buffered().let(::DataInputStream).use(decode) }
        catch (_: Exception) { file.delete(); null }
    }

    private fun write(key: String, encode: (DataOutputStream) -> Unit) = synchronized(lock) {
        val temp = File(dir, "$key.part")
        try {
            dir.mkdirs()
            temp.outputStream().buffered().let(::DataOutputStream).use(encode)
            TaskExecution.check()
            Files.move(temp.toPath(), File(dir, key).toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: IOException) { /* Cache space must not block reading. */ }
        finally { temp.delete() }
    }

    fun regions(id: String, w: Int, h: Int): List<Region>? = read(id) { input ->
        val sw = input.readInt(); val sh = input.readInt()
        require(sw in 1..1920 && sh in 1..1920)
        fun coord(size: Int, original: Int) = input.readInt() * size / original
        List(input.readInt().also { require(it in 0..40) }) {
            val box = Rect(coord(w, sw), coord(h, sh), coord(w, sw), coord(h, sh))
            require(box.left >= 0 && box.top >= 0 && box.right <= w && box.bottom <= h && minOf(box.width(), box.height()) >= 4)
            Region(box, input.readUTF().also { require(it.isNotBlank()) }, input.readFloat(),
                when (input.readByte().toInt()) { 1 -> true; 0 -> false; else -> null }, input.readBoolean())
        }
    }

    fun store(id: String, w: Int, h: Int, regions: List<Region>) {
        write(id) { out ->
            out.writeInt(w); out.writeInt(h); out.writeInt(regions.size)
            for (region in regions) {
                with(region.box) { out.writeInt(left); out.writeInt(top); out.writeInt(right); out.writeInt(bottom) }
                out.writeUTF(region.text); out.writeFloat(region.confidence)
                out.writeByte(when (region.vertical) { true -> 1; false -> 0; null -> -1 })
                out.writeBoolean(region.effect)
            }
        }
    }

    fun page(id: String): MangaPage? = read(id) { input ->
        val w = input.readInt(); val h = input.readInt()
        require(w in 1..1920 && h in 1..1920)
        val text = input.readUTF()
        var pixels = 0L
        val tiles = List(input.readInt().also { require(it in 0..40) }) {
            val x = input.readInt(); val y = input.readInt()
            val data = ByteArray(input.readInt().also { require(it in 1..16000000) })
            input.readFully(data)
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(data, 0, data.size, opts)
            require(x in 0 until w && y in 0 until h && opts.outWidth in 1..w-x && opts.outHeight in 1..h-y)
            pixels += opts.outWidth * opts.outHeight
            require(pixels <= 5000000)
            MangaPage.Tile(x, y, checkNotNull(BitmapFactory.decodeByteArray(data, 0, data.size)))
        }
        MangaPage(w, h, tiles, text)
    }

    fun storePage(id: String, page: MangaPage) {
        write(id) { out ->
            out.writeInt(page.width); out.writeInt(page.height); out.writeUTF(page.text); out.writeInt(page.tiles.size)
            for (tile in page.tiles) {
                val data = ByteArrayOutputStream()
                if (!tile.image.compress(Bitmap.CompressFormat.PNG, 100, data)) throw IOException()
                out.writeInt(tile.x); out.writeInt(tile.y); out.writeInt(data.size()); data.writeTo(out)
            }
        }
        trim()
    }
}

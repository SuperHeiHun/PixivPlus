package com.heihun.pixivplus.core.log

import android.content.Context
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.heihun.pixivplus.core.Runtime
import com.heihun.pixivplus.core.config.ConfigKeys
import java.io.File
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

object LogExporter {

    const val DIRECTORY_NAME = LogExportPolicy.DIRECTORY_NAME

    fun export(context: Context, prefix: String = "log"): String? {
        return try {
            LogExportPolicy.requirePrefix(prefix)
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date())
            val name = "$prefix-$stamp-${UUID.randomUUID().toString().take(8)}.txt"
            val text = ModuleLog.dump().joinToString("\n")
            val folder = Runtime.configOrNull()?.get(ConfigKeys.LOG_SAVE_FOLDER_URI).orEmpty()
            when {
                folder.isNotBlank() -> writeDocument(context, folder, name, text)
                Build.VERSION.SDK_INT >= 29 -> writeDownloads(context, name, text)
                else -> writeLegacy(name, text)
            }
        } catch (t: Throwable) {
            ModuleLog.e("LogExporter", "export failed", t)
            null
        }
    }

    private fun writeDocument(context: Context, folder: String, name: String, text: String): String {
        val tree = Uri.parse(folder)
        require(tree.scheme == "content" && DocumentsContract.isTreeUri(tree)) { "Invalid log folder" }
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val resolver = context.contentResolver
        val uri = DocumentsContract.createDocument(resolver, parent, "text/plain", name)
            ?: error("Cannot create log document")
        try {
            (resolver.openOutputStream(uri, "w") ?: error("Cannot open log document")).use {
                it.write(text.toByteArray(Charsets.UTF_8))
            }
            return uri.toString()
        } catch (t: Exception) {
            try { DocumentsContract.deleteDocument(resolver, uri) } catch (_: Exception) { }
            throw t
        }
    }

    @androidx.annotation.RequiresApi(29)
    private fun writeDownloads(context: Context, name: String, text: String): String {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, LogExportPolicy.RELATIVE_DIRECTORY)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("Cannot create log file")
        try {
            (resolver.openOutputStream(uri, "w") ?: error("Cannot open log file")).use {
                it.write(text.toByteArray(Charsets.UTF_8))
            }
            val published = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            check(resolver.update(uri, published, null, null) == 1) { "Cannot publish log file" }
            return "${LogExportPolicy.DEFAULT_LOCATION}/$name"
        } catch (t: Exception) {
            try { resolver.delete(uri, null, null) } catch (_: Exception) { }
            throw t
        }
    }

    @Suppress("DEPRECATION")
    private fun writeLegacy(name: String, text: String): String {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), DIRECTORY_NAME)
        check(dir.mkdirs() || dir.isDirectory) { "Cannot create log directory" }
        val file = File(dir, name)
        Files.createFile(file.toPath()) // 不覆盖任何已有文件。
        try {
            file.writeText(text, Charsets.UTF_8)
            return file.absolutePath
        } catch (t: Exception) {
            file.delete()
            throw t
        }
    }
}

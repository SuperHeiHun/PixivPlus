package com.heihun.pixivplus.feature.translate

import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.heihun.pixivplus.core.config.ConfigKeys as K
import com.heihun.pixivplus.core.i18n.WorkText as W
import com.heihun.pixivplus.core.imagetranslate.MangaPage
import com.heihun.pixivplus.core.imagetranslate.MangaProcessor
import com.heihun.pixivplus.core.media.OutputTransaction
import com.heihun.pixivplus.core.media.SavedFile
import com.heihun.pixivplus.core.task.TaskExecution
import com.heihun.pixivplus.core.task.TaskHandle
import com.heihun.pixivplus.feature.ConfigStoreRegistry

/** Owned by one reader, all page processing runs serially. Only the requested index changes on the UI thread. */
internal class MangaSession(private val context: Context, val work: MangaSource) {
    private val store = ConfigStoreRegistry.store
    private val processor = MangaProcessor(context, store)
    val results = MangaResults()
    fun restore(result: MangaResults.Result) = processor.cachedPage(result.key)?.also { results.remember(result, it) }
    fun matchesRecognitionSettings() = processor.matchesRecognitionSettings()
    private val previous = mutableMapOf<Int, String>()
    private val endings = mutableMapOf<Int, String>()
    @Volatile var requested = work.index
    @Volatile var processing = work.index
    @Volatile var automatic = false
    @Volatile var prefetching = false

    fun wifi() = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
    }.getOrDefault(false)

    fun canPrefetch() = automatic && requested + 1 < work.urls.size && store.get(K.MANGA_PREFETCH) && wifi()

    fun page(index: Int, bitmap: (() -> Bitmap)? = null): MangaPage {
        TaskExecution.check()
        check(store.get(K.IMAGE_TRANSLATE_HOLD) || store.get(K.IMAGE_TRANSLATE_MENU))
        processing = index
        val url = work.urls[index]
        val contextText = previous.getOrPut(index) { endings[index - 1].orEmpty() }
        val page = processor.process(url, contextText) {
            if (bitmap != null) processor.sample(bitmap()) else processor.download(url)
        }
        endings[index] = page.text.takeLast(600)
        results.record(index, processor.pageKey(url, contextText), page)
        return page
    }

    fun saveCurrent(handle: TaskHandle, bitmap: Bitmap, page: MangaPage, index: Int) {
        processing = index
        OutputTransaction(context, store.get(K.ILLUST_SAVE_FOLDER_URI)).use { output ->
            val file = processor.save(output, output.root, "${work.id}_p${index}_translated", processor.sample(bitmap), page)
            output.commit()
            handle.recordFiles(listOf(file))
        }
    }

    fun batch(handle: TaskHandle, save: Boolean, display: (Int, MangaPage) -> Unit): Int {
        val remaining = work.urls.indices.toMutableSet()
        val files = mutableListOf<SavedFile>()
        var empty = 0
        val output = if (save) OutputTransaction(context, store.get(K.ILLUST_SAVE_FOLDER_URI)) else null
        output.use {
            val folder = output?.createDirectory("${work.id}_translated")
            while (remaining.isNotEmpty()) {
                TaskExecution.check()
                val index = next(remaining, requested)
                processing = index
                val number = work.urls.size - remaining.size + 1
                TaskExecution.progress("${W.MANGA_ALL()} $number/${work.urls.size}", number, work.urls.size)
                var bitmap: Bitmap? = null
                fun original(): Bitmap = bitmap ?: processor.download(work.urls[index]).also { bitmap = it }
                val result = page(index, if (save) ::original else null)
                if (result.tiles.isEmpty()) empty++
                if (index == requested) display(index, result)
                if (output != null && folder != null) {
                    files += processor.save(output, folder, "${work.id}_p${index}_translated", original(), result)
                }
                remaining.remove(index)
            }
            output?.commit()
            if (save) handle.recordFiles(files)
        }
        return empty
    }

    companion object {
        fun next(remaining: Set<Int>, visible: Int): Int = if (visible in remaining) visible else remaining.first()
    }
}

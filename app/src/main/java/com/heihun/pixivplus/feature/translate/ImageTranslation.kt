package com.heihun.pixivplus.feature.translate

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.Toast
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.i18n.WorkText as W
import com.heihun.pixivplus.core.imagetranslate.ImageOcr
import com.heihun.pixivplus.core.imagetranslate.JapaneseModels
import com.heihun.pixivplus.core.task.TaskExecution
import com.heihun.pixivplus.core.task.TaskHandle
import com.heihun.pixivplus.core.task.TaskKind
import com.heihun.pixivplus.core.task.TaskManager
import com.heihun.pixivplus.core.translate.Translator
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import java.io.File
import java.util.concurrent.Executors

internal object ImageTranslation {
    const val FULLSCREEN = "jp.pxv.android.feature.illustviewer.fullscreen.FullScreenImageActivity"
    const val ID = 0x00f30004
    private val executor = Executors.newSingleThreadExecutor()
    private var task: TaskHandle? = null
    private var layer: ImageTranslationLayer? = null
    private var pending: BitmapDrawable? = null

    private fun current(activity: Activity): ImageView? {
        val root = activity.window.decorView
        val fullscreen = activity.javaClass.name == FULLSCREEN
        fun id(name: String) = activity.resources.getIdentifier(name, "id", "jp.pxv.android")
        val imageId = id(if (fullscreen) "photo_view" else "image_view")
        val restricted = id("illust_detail_restricted_view")
        if (imageId == 0 || (!fullscreen && restricted == 0)) return null
        val rect = Rect()
        var candidate: ImageView? = null
        var best = 0
        fun visit(view: View) {
            if (view.visibility != View.VISIBLE || view.alpha <= 0f || !view.getGlobalVisibleRect(rect)) return
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) visit(view.getChildAt(i))
            } else if (view is ImageView && view.id == imageId && view.drawable is BitmapDrawable) {
                if (!fullscreen && (view.parent as? ViewGroup)?.findViewById<View>(restricted)?.visibility != View.GONE) return
                val area = rect.width() * rect.height()
                if (area > best) { best = area; candidate = view }
            }
        }
        visit(root)
        return candidate
    }

    fun clear() {
        layer?.dispose()
        layer = null
        task?.let { TaskManager.cancel(it.record.id) }
        pending = null
        task = null
    }

    fun title(activity: Activity): String? {
        if (!JapaneseModels.ready(File(activity.noBackupFilesDir, "pixivplus-ocr"))) {
            clear()
            return null
        }
        val image = current(activity)
        val old = layer
        if (old != null && (old.disposed || image !== old.image || image.drawable !== old.source)) clear()
        if (pending != null && pending !== image?.drawable) clear()
        return when {
            task != null -> W.IMAGE_CANCEL()
            layer?.showing == true -> W.IMAGE_ORIGINAL()
            layer != null -> W.IMAGE_RESULT()
            image != null -> W.IMAGE_TRANSLATE()
            else -> null
        }
    }

    fun click(activity: Activity) {
        val store = ConfigStoreRegistry.store
        if (!store.get(ConfigKeys.TRANSLATE_ENABLED)) return
        fun message(text: String) = Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()
        val root = File(activity.noBackupFilesDir, "pixivplus-ocr")
        if (!JapaneseModels.ready(root)) return message(W.OCR_MISSING())
        title(activity)
        if (task != null) return clear()
        layer?.let { it.toggle(); return }
        val image = current(activity) ?: return message(W.IMAGE_NOT_READY())
        val source = image.drawable as? BitmapDrawable ?: return message(W.IMAGE_NOT_READY())
        val bitmap = source.bitmap ?: return message(W.IMAGE_NOT_READY())
        if (bitmap.isRecycled || minOf(bitmap.width, bitmap.height) < 80) return message(W.IMAGE_NOT_READY())
        val handle = TaskManager.begin(TaskKind.TRANSLATE, W.IMAGE_TRANSLATE())
        task = handle
        pending = source
        message(W.TRANSLATING())
        executor.execute {
            var failure = W.OCR_FAILURE()
            val result = runCatching {
                handle.execute {
                    TaskExecution.check()
                    val scale = minOf(1.0, 1920.0 / maxOf(bitmap.width, bitmap.height))
                    val reduced = Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1),
                        (bitmap.height * scale).toInt().coerceAtLeast(1), true)
                    val sample = if (reduced === bitmap || reduced.config != Bitmap.Config.ARGB_8888)
                        checkNotNull(reduced.copy(Bitmap.Config.ARGB_8888, false)) else reduced
                    val regions = ImageOcr.recognize(root, sample)
                    failure = W.IMAGE_NO_TEXT()
                    check(regions.isNotEmpty()) { failure }
                    failure = W.TRANSLATION_REQUEST_FAILED()
                    val translated = regions.mapIndexed { index, region ->
                        TaskExecution.progress(W.TRANSLATING(), index + 1, regions.size)
                        val text = Translator.translate(store, region.text).text
                        check(!text.isNullOrBlank()) { failure }
                        region.copy(text = text)
                    }
                    sample to translated
                }
            }
            activity.runOnUiThread {
                if (task !== handle) return@runOnUiThread
                task = null
                pending = null
                if (activity.isFinishing || activity.isDestroyed || handle.token.isCancelled ||
                    !store.get(ConfigKeys.TRANSLATE_ENABLED) || image.drawable !== source || current(activity) !== image) return@runOnUiThread
                val (sample, regions) = result.getOrNull() ?: return@runOnUiThread message(failure)
                layer = ImageTranslationLayer(image, source, sample, regions)
            }
        }
    }
}

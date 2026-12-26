package com.heihun.pixivplus.feature.translate

import android.app.Activity
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.Toast
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.i18n.WorkText as W
import com.heihun.pixivplus.core.imagetranslate.OcrMode
import com.heihun.pixivplus.core.imagetranslate.ImageService
import com.heihun.pixivplus.core.task.TaskHandle
import com.heihun.pixivplus.core.task.TaskKind
import com.heihun.pixivplus.core.task.TaskManager
import com.heihun.pixivplus.core.task.TaskState
import com.heihun.pixivplus.core.imagetranslate.MangaPage
import com.heihun.pixivplus.core.i18n.CommonText as C
import com.heihun.pixivplus.ui.panel.ChoiceDialog
import com.heihun.pixivplus.ui.panel.ConfirmDialog
import com.heihun.pixivplus.ui.panel.OcrSettingsDialog
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import java.io.File
import java.util.concurrent.Executors

internal object ImageTranslation {
    const val FULLSCREEN = "jp.pxv.android.feature.illustviewer.fullscreen.FullScreenImageActivity"
    const val ID = 0x00f30004
    const val TOOLS = 0x00f30005
    private val executor = Executors.newSingleThreadExecutor()
    private var task: TaskHandle? = null
    private val dialogs = ImageTranslationDialogs()
    private var layer: ImageTranslationLayer? = null
    private var pending: Drawable? = null
    private var session: MangaSession? = null
    private var attempted: Drawable? = null
    private var batch = false
    private var background: TaskHandle? = null
    private val instance = java.util.UUID.randomUUID().toString()

    // The host can keep the final bitmap inside a transition. Never use the outgoing placeholder.
    private fun bitmapOf(source: Drawable?): BitmapDrawable? {
        var current = source
        repeat(6) {
            val value = current ?: return null
            current = when (value) {
                is BitmapDrawable -> return value.takeIf { it.bitmap?.isRecycled == false }
                is LayerDrawable -> if (value.numberOfLayers > 0) value.getDrawable(value.numberOfLayers - 1) else null
                is DrawableWrapper -> value.drawable
                else -> value.current.takeUnless { it === value }
            }
        }
        return null
    }

    fun enabled(): Boolean = ConfigStoreRegistry.store.run {
        get(ConfigKeys.IMAGE_TRANSLATE_HOLD) || get(ConfigKeys.IMAGE_TRANSLATE_MENU)
    }

    fun current(activity: Activity): ImageView? {
        if (activity.javaClass.name != FULLSCREEN) return null
        val root = activity.window.decorView
        val imageId = activity.resources.getIdentifier("photo_view", "id", "jp.pxv.android")
        if (imageId == 0) return null
        val rect = Rect()
        var candidate: ImageView? = null
        var best = 0
        fun visit(view: View) {
            if (view.visibility != View.VISIBLE || view.alpha <= 0f || !view.getGlobalVisibleRect(rect)) return
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) visit(view.getChildAt(i))
            } else if (view is ImageView && view.id == imageId && bitmapOf(view.drawable) != null) {
                val area = rect.width() * rect.height()
                if (area > best) { best = area; candidate = view }
            }
        }
        visit(root)
        return candidate
    }

    private fun cancelPage() {
        if (layer != null) attempted = null
        layer?.dispose()
        layer = null
        background?.let { TaskManager.cancel(it.record.id) }
        background = null
        session?.prefetching = false
        if (batch) return
        dialogs.dismiss()
        task?.let { TaskManager.cancel(it.record.id) }
        pending = null
        task = null
    }

    fun clear() {
        batch = false
        cancelPage()
        session = null
        attempted = null
    }

    private fun message(activity: Activity, text: String) = Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()

    private fun source(activity: Activity, image: ImageView): MangaSource {
        MangaSource.resolve(activity, image)?.let { return it }
        // A missing host binding only permits manual translation of the visible bitmap.
        val version = "$instance:${System.identityHashCode(image.drawable)}:${bitmapOf(image.drawable)?.bitmap?.generationId}"
        return MangaSource(0, listOf(version), 0)
    }

    private fun reader(activity: Activity, work: MangaSource): MangaSession {
        val old = session
        if (old != null && old.work.id == work.id && old.work.urls == work.urls && old.matchesRecognitionSettings()) {
            old.requested = work.index
            return old
        }
        clear()
        return MangaSession(activity.applicationContext, work).also { session = it }
    }

    private fun ready(activity: Activity) = ImageService.direct(ConfigStoreRegistry.store) || ImageService.activeServer(ConfigStoreRegistry.store) != null ||
        File(activity.noBackupFilesDir, "pixivplus-ocr").let { OcrMode.selected(it, ConfigStoreRegistry.store).ready(it) }

    private fun requireModels(activity: Activity): Boolean {
        if (ready(activity)) return true
        clear()
        OcrSettingsDialog.show(activity)
        return false
    }

    fun title(activity: Activity): String {
        if (session == null) return W.IMAGE_TRANSLATE()
        if (!ready(activity)) {
            clear()
            return W.IMAGE_TRANSLATE()
        }
        val image = current(activity)
        val old = layer
        if (old != null && (old.disposed || image !== old.image || image.drawable !== old.source)) cancelPage()
        if (pending != null && pending !== image?.drawable) cancelPage()
        if (image != null && session != null) {
            val work = source(activity, image)
            val active = reader(activity, work)
            if (active.prefetching && !active.canPrefetch()) background?.let { TaskManager.cancel(it.record.id) }
            if (active.automatic && !batch && layer == null && task == null && attempted !== image.drawable)
                submit(activity, image, active)
        }
        return when {
            task != null -> W.IMAGE_CANCEL()
            layer?.showing == true -> W.IMAGE_ORIGINAL()
            layer != null -> W.IMAGE_RESULT()
            else -> W.IMAGE_TRANSLATE()
        }
    }

    fun click(activity: Activity) {
        if (!enabled() || activity.javaClass.name != FULLSCREEN) return
        if (!requireModels(activity)) return
        if (task != null) return clear()
        val image = current(activity) ?: return message(activity, W.IMAGE_NOT_READY())
        val active = reader(activity, source(activity, image))
        if (layer?.image !== image || layer?.source !== image.drawable || layer?.disposed == true) cancelPage()
        layer?.let { it.toggle(); return }
        submit(activity, image, active)
    }

    private fun submit(activity: Activity, image: ImageView, active: MangaSession) {
        val drawable = image.drawable ?: return message(activity, W.IMAGE_NOT_READY())
        val bitmap = bitmapOf(drawable)?.bitmap ?: return message(activity, W.IMAGE_NOT_READY())
        val index = active.requested
        cancelPage()
        attempted = drawable
        val handle = TaskManager.begin(TaskKind.TRANSLATE, W.IMAGE_TRANSLATE())
        task = handle
        pending = drawable
        dialogs.progress(activity, handle, isCurrent = { task === handle }, cancel = ::clear)
        executor.execute {
            val result = runCatching { handle.execute { active.page(index) { bitmap } } }
            activity.runOnUiThread {
                if (task !== handle) return@runOnUiThread
                dialogs.dismiss()
                task = null
                pending = null
                if (activity.isFinishing || activity.isDestroyed || handle.token.isCancelled || handle.record.state == TaskState.CANCELLED ||
                    !enabled() || image.drawable !== drawable ||
                    current(activity) !== image || source(activity, image).version != active.work.urls[index]) return@runOnUiThread
                val page = result.getOrNull() ?: return@runOnUiThread dialogs.failure(activity,
                    result.exceptionOrNull()?.message?.takeIf { it == W.TRANSLATION_REQUEST_FAILED() || it == W.MANGA_REMOTE_ERROR() } ?: W.OCR_FAILURE()) {
                    if (session === active && task == null && current(activity)?.drawable === drawable &&
                        source(activity, image).version == active.work.urls[index]) click(activity)
                }
                if (page.tiles.isEmpty()) message(activity, W.IMAGE_NO_TEXT())
                else layer = ImageTranslationLayer(image, drawable, page)
                if (active.canPrefetch()) prefetch(activity, active, index + 1)
            }
        }
    }

    private fun prefetch(activity: Activity, active: MangaSession, index: Int) {
        val handle = TaskManager.begin(TaskKind.TRANSLATE, W.MANGA_PREFETCH())
        background = handle
        active.prefetching = true
        executor.execute {
            runCatching { handle.execute { if (active.canPrefetch() && index == active.requested + 1) active.page(index) } }
            activity.runOnUiThread {
                if (background === handle) { background = null; active.prefetching = false }
            }
        }
    }

    fun tools(activity: Activity) {
        if (!enabled() || activity.javaClass.name != FULLSCREEN || !requireModels(activity)) return
        val image = current(activity) ?: return message(activity, W.IMAGE_NOT_READY())
        val drawable = image.drawable ?: return message(activity, W.IMAGE_NOT_READY())
        val bitmap = bitmapOf(drawable) ?: return message(activity, W.IMAGE_NOT_READY())
        val work = source(activity, image)
        val active = reader(activity, work)
        val actions = linkedMapOf<String, () -> Unit>()
        if (task == null) actions[title(activity)] = { click(activity) }
        if (task != null) actions[W.IMAGE_CANCEL()] = { clear() }
        if (active.automatic) actions[W.MANGA_STOP()] = {
            active.automatic = false
            background?.let { TaskManager.cancel(it.record.id) }
        }
        if (task == null) {
            if (!ImageService.direct(ConfigStoreRegistry.store) && ImageService.activeServer(ConfigStoreRegistry.store) == null) actions[W.OCR_MODE()] = {
                OcrSettingsDialog.choose(activity, true) {
                    if (session === active && current(activity)?.drawable === drawable && task == null) {
                        clear()
                        if (ready(activity)) click(activity)
                    }
                }
            } else actions[W.OCR_MODE()] = { OcrSettingsDialog.show(activity) }
            val page = layer?.takeIf { it.source === drawable && !it.disposed }?.page
            if (page != null) {
                actions[W.MANGA_TEXT()] = {
                    ConfirmDialog.show(activity, W.MANGA_TEXT(), page.text, C.CLOSE(), selectableMessage = true) {}
                }
                actions[W.MANGA_SAVE()] = { runBatch(activity, active, true, page to bitmap) }
            }
            if (work.urls.size > 1) {
                fun confirm(label: String, run: () -> Unit) {
                    actions[label] = {
                        ConfirmDialog.show(activity, label, W.MANGA_CONFIRM(work.urls.size)) {
                            if (session === active && current(activity)?.drawable === drawable) run()
                        }
                    }
                }
                if (!active.automatic) confirm(W.MANGA_START()) {
                    active.automatic = true
                    submit(activity, image, active)
                }
                confirm(W.MANGA_ALL()) { runBatch(activity, active, false) }
                confirm(W.MANGA_SAVE_ALL()) { runBatch(activity, active, true) }
            }
        }
        ChoiceDialog.show(activity, W.MANGA_TOOLS(), actions.keys.toList(), -1) { i ->
            if (session === active && current(activity)?.drawable === drawable) actions.values.elementAt(i).invoke()
        }
    }

    private fun runBatch(activity: Activity, active: MangaSession, save: Boolean,
                         single: Pair<MangaPage, BitmapDrawable>? = null) {
        if (task != null) return
        background?.let { TaskManager.cancel(it.record.id) }
        val handle = TaskManager.begin(TaskKind.TRANSLATE, when {
            single != null -> W.MANGA_SAVE(); save -> W.MANGA_SAVE_ALL(); else -> W.MANGA_ALL()
        })
        val first = active.requested
        batch = true
        task = handle
        if (single == null) dialogs.progress(activity, handle, active, { task === handle }, ::clear)
        else message(activity, handle.record.title)
        executor.execute {
            val result = runCatching {
                handle.execute {
                    if (single != null) {
                        active.saveCurrent(handle, single.second.bitmap, single.first, first)
                        0
                    } else active.batch(handle, save) { index, page ->
                        activity.runOnUiThread {
                            if (task !== handle || handle.token.isCancelled) return@runOnUiThread
                            val image = current(activity) ?: return@runOnUiThread
                            if (source(activity, image).version != active.work.urls[index]) return@runOnUiThread
                            layer?.dispose()
                            attempted = image.drawable
                            layer = if (page.tiles.isEmpty()) null else ImageTranslationLayer(image, image.drawable, page)
                        }
                    }
                }
            }
            activity.runOnUiThread {
                if (task !== handle) return@runOnUiThread
                dialogs.dismiss()
                task = null
                batch = false
                if (handle.token.isCancelled || handle.record.state == TaskState.CANCELLED ||
                    activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                val empty = result.getOrNull() ?: return@runOnUiThread if (single == null)
                    dialogs.failure(activity, W.MANGA_FAILURE(active.processing + 1))
                else message(activity, W.MANGA_FAILURE(first + 1))
                if (single == null) active.automatic = true
                message(activity, if (single != null) C.SAVED(handle.record.files.firstOrNull()?.name.orEmpty())
                    else W.MANGA_FINISH(active.work.urls.size, empty))
            }
        }
    }
}

package com.heihun.pixivplus.ui.panel

import android.app.Activity
import android.widget.LinearLayout
import android.widget.TextView
import com.heihun.pixivplus.core.i18n.SettingsText as S
import android.widget.Toast
import com.heihun.pixivplus.core.i18n.CommonText as C
import com.heihun.pixivplus.core.i18n.WorkText as W
import com.heihun.pixivplus.core.imagetranslate.JapaneseModels
import com.heihun.pixivplus.core.imagetranslate.NarModels
import com.heihun.pixivplus.core.imagetranslate.PaddleDetector
import com.heihun.pixivplus.core.imagetranslate.MangaDetector
import com.heihun.pixivplus.core.imagetranslate.DetectorMode
import com.heihun.pixivplus.core.imagetranslate.OcrMode
import com.heihun.pixivplus.core.imagetranslate.ImageService
import com.heihun.pixivplus.core.imagetranslate.VisionMode
import com.heihun.pixivplus.core.imagetranslate.MangaCache
import com.heihun.pixivplus.core.imagetranslate.OcrRuntime
import com.heihun.pixivplus.core.imagetranslate.OcrRuntimeCatalog
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.ui.UiKit
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

internal object OcrSettingsDialog {
    private val busy = AtomicBoolean()

    private fun LinearLayout.addAction(button: TextView, top: Int = 12) {
        button.minHeight = UiKit.dp(context, 48)
        addView(button, LinearLayout.LayoutParams(-1, -2).apply {
            val inset = UiKit.dp(context, 16)
            setMargins(inset, UiKit.dp(context, top), inset, 0)
        })
    }

    private fun LinearLayout.actionCard(): LinearLayout = UiKit.card(context).also {
        it.setPadding(0, 0, 0, UiKit.dp(context, 16))
        addView(it)
    }

    private fun OcrMode.label(): String = when (this) {
        OcrMode.BEST -> W.OCR_BEST()
        OcrMode.FAST -> W.OCR_FAST()
        OcrMode.NAR -> W.NAR_TITLE()
        OcrMode.BEST_NAR -> W.OCR_BEST() + " + NAR"
        OcrMode.FAST_NAR -> W.OCR_FAST() + " + NAR"
    }

    private fun OcrMode.option(root: File) = if (ready(root)) label() else "${label()} · ${W.OCR_REQUIRED()}"

    fun choose(activity: Activity, preview: Boolean, changed: () -> Unit) {
        val store = ConfigStoreRegistry.store
        val root = File(activity.noBackupFilesDir, "pixivplus-ocr")
        val modes = OcrMode.entries
        val selected = OcrMode.selected(root, store)
        val options = modes.map { it.option(root) }
        ChoiceDialog.show(activity, W.OCR_MODE(), options, modes.indexOf(selected), W.OCR_MODE_HINT()) { index ->
            val mode = modes[index]
            store.put(ConfigKeys.MANGA_OCR_MODE, mode.name)
            changed()
            if (preview && !mode.ready(root)) show(activity)
        }
    }

    fun show(activity: Activity) {
        if (com.heihun.pixivplus.ui.AuthorBlacklistActivity.open(activity, image = true)) return
        val dialog = UiKit.dialog(activity)
        val surface = UiKit.dialogSurface(activity)
        val cancel = AtomicBoolean()
        surface.addView(UiKit.dialogHeader(activity, S.IMAGE_TRANSLATE_SETTINGS(), null) {
            UiKit.dismissAnimated(dialog, surface)
        })
        surface.addView(UiKit.maxHeightScroll(activity, 440).apply { addView(content(activity, cancel)) })
        dialog.setOnDismissListener { cancel.set(true) }
        dialog.setContentView(surface)
        dialog.show()
        UiKit.applyDialogWidth(dialog, 0.92f, 520)
        UiKit.animateDialogIn(surface)
    }

    fun content(activity: Activity, cancel: AtomicBoolean): android.widget.LinearLayout {
        val root = File(activity.noBackupFilesDir, "pixivplus-ocr")
        val content = android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            val pad = UiKit.dp(activity, 16)
            setPadding(0, pad / 2, 0, pad)
        }
        val store = ConfigStoreRegistry.store
        val remote = UiKit.tonalButton(activity, W.MANGA_REMOTE())
        val vision = UiKit.tonalButton(activity, W.MANGA_VISION())
        fun refreshUploads() {
            remote.text = if (ImageService.server(store) == null) W.MANGA_REMOTE() else "${W.MANGA_REMOTE()} · ${W.MANGA_REVOKE()}"
            vision.text = if (ImageService.vision(store) == null) W.MANGA_VISION() else "${W.MANGA_VISION()} · ${W.MANGA_REVOKE()}"
        }
        content.addView(UiKit.paragraph(activity, S.IMAGE_TRANSLATE_HINT()))
        val card = UiKit.card(activity)
        card.addView(UiKit.switchRow(activity, S.IMAGE_TRANSLATE_ENABLED(), S.IMAGE_TRANSLATE_ENABLED_HINT(),
            store.get(ConfigKeys.IMAGE_TRANSLATE_ENABLED)) {
            store.put(ConfigKeys.IMAGE_TRANSLATE_ENABLED, it)
        })
        card.addView(UiKit.divider(activity, 16, 16))
        card.addView(UiKit.switchRow(activity, S.IMAGE_TRANSLATE_HOLD(), null, store.get(ConfigKeys.IMAGE_TRANSLATE_HOLD)) {
            store.put(ConfigKeys.IMAGE_TRANSLATE_HOLD, it)
        })
        card.addView(UiKit.divider(activity, 16, 16))
        card.addView(UiKit.switchRow(activity, S.IMAGE_TRANSLATE_MENU(), null, store.get(ConfigKeys.IMAGE_TRANSLATE_MENU)) {
            store.put(ConfigKeys.IMAGE_TRANSLATE_MENU, it)
        })
        card.addView(UiKit.divider(activity, 16, 16))
        card.addView(UiKit.menuRow(activity, S.TRANSLATE_PROVIDER(), S.TRANSLATE_TARGET()) {
            TranslationSettingsDialog.show(activity) {
                if (!store.get(ConfigKeys.VISION_CUSTOM)) store.put(ConfigKeys.VISION_GRANT, "")
                refreshUploads()
            }
        })
        content.addView(card)
        addVision(activity, content, vision, ::refreshUploads)
        content.addView(UiKit.sectionTitle(activity, W.IMAGE_ALERTS()))
        content.addView(UiKit.card(activity).apply {
            addView(UiKit.switchRow(activity, W.IMAGE_PROGRESS_DIALOG(), null, store.get(ConfigKeys.IMAGE_PROGRESS_DIALOG)) {
                store.put(ConfigKeys.IMAGE_PROGRESS_DIALOG, it)
            })
            addView(UiKit.divider(activity, 16, 16))
            addView(UiKit.switchRow(activity, W.IMAGE_FAILURE_DIALOG(), null, store.get(ConfigKeys.IMAGE_FAILURE_DIALOG)) {
                store.put(ConfigKeys.IMAGE_FAILURE_DIALOG, it)
            })
        })
        addReadingOptions(activity, content)
        content.addView(UiKit.sectionTitle(activity, W.OCR_MODE()))
        val picker = UiKit.tonalButton(activity, "")
        val detectorPicker = UiKit.tonalButton(activity, "")
        val detectors = DetectorMode.entries
        val detectorLabels = listOf(W.DETECTOR_NONE(), W.DETECTOR_TITLE(), W.DETECTOR_D_TITLE())
        fun refreshMode() {
            val mode = OcrMode.selected(root, store)
            picker.text = mode.option(root)
            val detection = DetectorMode.selected(store)
            detectorPicker.text = detectorLabels[detectors.indexOf(detection)] +
                if (detection.ready(root)) "" else " · ${W.OCR_REQUIRED()}"
        }
        picker.setOnClickListener { choose(activity, false, ::refreshMode) }
        detectorPicker.setOnClickListener {
            ChoiceDialog.show(activity, W.DETECTOR_PICKER(), detectorLabels,
                detectors.indexOf(DetectorMode.selected(store)), W.DETECTOR_D_HINT()) { index ->
                store.put(ConfigKeys.MANGA_DETECTOR, detectors[index].name)
                refreshMode()
            }
        }
        refreshMode()
        content.actionCard().apply {
            addView(UiKit.paragraph(activity, W.OCR_HINT()))
            addAction(picker)
            addAction(detectorPicker)
        }
        content.addView(UiKit.sectionTitle(activity, W.OCR_RESOURCES()))
        content.addView(UiKit.card(activity).apply {
            addView(UiKit.menuRow(activity, W.IMAGE_MODELS(), W.MODELS_DIALOG_HINT()) {
                if (!cancel.get()) downloads(activity, content, root, runtimes = false, ::refreshMode)
            })
            addView(UiKit.divider(activity, 16, 16))
            addView(UiKit.menuRow(activity, W.RUNTIME_TITLE(), W.RUNTIME_DIALOG_HINT()) {
                if (!cancel.get()) downloads(activity, content, root, runtimes = true, ::refreshMode)
            })
        })
        addOptions(activity, content, remote, ::refreshUploads)
        return content
    }

    /** Shared by image settings and cache management; opening never starts a download or enables translation. */
    fun manageModels(activity: Activity, owner: LinearLayout, runtimes: Boolean = false, changed: () -> Unit = {}) {
        downloads(activity, owner, File(activity.noBackupFilesDir, "pixivplus-ocr"), runtimes, changed)
    }

    private fun downloads(activity: Activity, owner: LinearLayout, root: File,
                          runtimes: Boolean, refreshMode: () -> Unit) {
        if (!owner.isAttachedToWindow || activity.isFinishing || activity.isDestroyed) return
        val dialog = UiKit.dialog(activity)
        val surface = UiKit.dialogSurface(activity)
        val cancel = AtomicBoolean()
        val title = if (runtimes) W.RUNTIME_TITLE() else W.IMAGE_MODELS()
        surface.addView(UiKit.dialogHeader(activity, title, W.DOWNLOAD_DIALOG_HINT()) {
            cancel.set(true)
            UiKit.dismissAnimated(dialog, surface)
        })
        surface.addView(UiKit.divider(activity))
        val list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, UiKit.dp(activity, 16))
        }
        if (runtimes) runtimeControls(activity, list, root, cancel, refreshMode)
        else {
            modelControls(activity, list, root, cancel, null, refreshMode)
            modelControls(activity, list, root, cancel, OcrMode.BEST, refreshMode)
            modelControls(activity, list, root, cancel, OcrMode.FAST, refreshMode)
            modelControls(activity, list, root, cancel, OcrMode.NAR, refreshMode)
            modelControls(activity, list, root, cancel, null, refreshMode, d = true)
        }
        val height = (activity.resources.displayMetrics.heightPixels /
            activity.resources.displayMetrics.density * 0.65f).toInt().coerceIn(160, 520)
        surface.addView(UiKit.maxHeightScroll(activity, height).apply { addView(list) })
        val detach = object : android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: android.view.View) = Unit
            override fun onViewDetachedFromWindow(view: android.view.View) {
                cancel.set(true)
                dialog.dismiss()
            }
        }
        owner.addOnAttachStateChangeListener(detach)
        dialog.setOnDismissListener {
            cancel.set(true)
            owner.removeOnAttachStateChangeListener(detach)
            if (owner.isAttachedToWindow) refreshMode()
        }
        dialog.setContentView(surface)
        dialog.show()
        UiKit.applyDialogWidth(dialog, 0.92f, 520)
        UiKit.animateDialogIn(surface)
    }

    private fun runtimeControls(activity: Activity, content: LinearLayout, root: File,
                                cancel: AtomicBoolean, refreshMode: () -> Unit) {
        content.addView(UiKit.paragraph(activity, W.RUNTIME_HINT()))
        val abi = OcrRuntime.abi()
        if (abi == null) {
            content.addView(UiKit.paragraph(activity, W.RUNTIME_UNSUPPORTED()))
            return
        }
        OcrRuntimeCatalog.archives.forEach { archive ->
            val panel = content.actionCard()
            panel.addView(UiKit.cardSectionTitle(activity, "${archive.id} · $abi"))
            fun mib(bytes: Long) = java.lang.String.format(java.util.Locale.ROOT, "%.2f MiB", bytes / 1048576.0)
            val sizes = W.RUNTIME_SIZES(mib(archive.bytes), mib(archive.files.getValue(abi).sumOf { it.bytes }))
            panel.addView(UiKit.paragraph(activity, sizes))
            val action = UiKit.filledButton(activity, W.OCR_DOWNLOAD())
            val remove = UiKit.dangerTextButton(activity, W.OCR_REMOVE())
            var running = false
            fun refresh() {
                action.text = if (archive.ready(root, abi)) W.OCR_INSTALLED() else W.OCR_DOWNLOAD()
                action.isEnabled = !archive.ready(root, abi)
                remove.visibility = if (archive.present(root, abi)) android.view.View.VISIBLE else android.view.View.GONE
            }
            fun start(delete: Boolean) {
                if (running) { cancel.set(true); return }
                if (!busy.compareAndSet(false, true)) return
                running = true
                cancel.set(false)
                remove.visibility = android.view.View.GONE
                action.isEnabled = !delete
                action.text = C.CANCEL()
                thread(name = "plp-ocr-runtime") {
                    val result = runCatching {
                        var last = -1
                        if (delete) archive.remove(root, abi) else archive.download(root, abi) { percent ->
                            check(!cancel.get())
                            if (percent != last) {
                                last = percent
                                activity.runOnUiThread { if (content.isAttachedToWindow) action.text = "${C.CANCEL()} · $percent%" }
                            }
                        }
                    }
                    busy.set(false)
                    activity.runOnUiThread {
                        running = false
                        if (!content.isAttachedToWindow) return@runOnUiThread
                        refresh()
                        refreshMode()
                        Toast.makeText(activity, when {
                            result.isSuccess && delete -> W.RUNTIME_REMOVED()
                            result.isSuccess -> W.OCR_INSTALLED()
                            cancel.get() -> C.CANCELLED()
                            result.exceptionOrNull()?.message == "OCR_MODEL_STORAGE_LIMIT" -> W.MODEL_STORAGE_LIMIT()
                            else -> W.RUNTIME_FAILED()
                        }, Toast.LENGTH_LONG).show()
                    }
                }
            }
            action.setOnClickListener {
                if (running) cancel.set(true) else ConfirmDialog.show(activity, W.RUNTIME_TITLE(),
                    "${W.RUNTIME_CONFIRM()}\n\n${archive.id}\n${java.net.URI(archive.url).host}\n$abi\n$sizes") {
                    if (content.isAttachedToWindow && !activity.isFinishing && !activity.isDestroyed) start(false)
                }
            }
            remove.setOnClickListener { start(true) }
            panel.addAction(action)
            panel.addAction(remove, 8)
            refresh()
        }
    }

    private fun modelControls(activity: Activity, content: android.widget.LinearLayout, root: File,
                              cancel: AtomicBoolean, mode: OcrMode?, refreshMode: () -> Unit, d: Boolean = false) {
        val version = mode?.version
        val pack = if (d) MangaDetector.pack else if (mode == null) PaddleDetector.pack else NarModels.pack
        val size = when (mode) {
            OcrMode.BEST -> "27.33 MiB"
            OcrMode.FAST -> "5.25 MiB"
            null -> if (d) "36.42 MiB" else "4.60 MiB"
            else -> "29.99 MiB"
        }
        val panel = content.actionCard()
        panel.addView(UiKit.cardSectionTitle(activity, "${mode?.label() ?: if (d) W.DETECTOR_D_TITLE() else W.DETECTOR_TITLE()} · $size"))
        val store = ConfigStoreRegistry.store
        if (mode == null) panel.addView(UiKit.paragraph(activity, if (d) W.DETECTOR_D_HINT() else W.DETECTOR_HINT()))
        if (mode == OcrMode.NAR) panel.addView(UiKit.paragraph(activity, W.NAR_HINT()))
        val action = UiKit.filledButton(activity, W.OCR_DOWNLOAD())
        val remove = UiKit.dangerTextButton(activity, W.OCR_REMOVE())
        fun refresh() {
            val partial = if (version == null) pack.present(root) else JapaneseModels.hasFiles(root, version)
            val ready = mode?.ready(root) ?: pack.ready(root)
            action.text = when {
                ready -> W.OCR_INSTALLED()
                partial -> W.OCR_PARTIAL()
                else -> W.OCR_DOWNLOAD()
            }
            action.isEnabled = true
            remove.visibility = if (partial)
                android.view.View.VISIBLE else android.view.View.GONE
        }
        var running = false
        fun start(delete: Boolean) {
            if (running) { cancel.set(true); return }
            if (!busy.compareAndSet(false, true)) return
            running = true
            cancel.set(false)
            remove.visibility = android.view.View.GONE
            action.isEnabled = !delete
            action.text = C.CANCEL()
            thread(name = "plp-models") {
                val result = runCatching {
                    if (delete) {
                        if (version == null) pack.remove(root) else JapaneseModels.remove(root, version)
                        if (mode == null && DetectorMode.selected(store) == if (d) DetectorMode.D else DetectorMode.PADDLE) {
                            store.put(ConfigKeys.MANGA_DETECTOR, DetectorMode.NONE.name)
                            store.put(ConfigKeys.MANGA_DETECT, false)
                        }
                    } else {
                        var last = -1
                        val progress = { percent: Int ->
                            check(!cancel.get())
                            if (percent != last) {
                                last = percent
                                activity.runOnUiThread {
                                    if (content.isAttachedToWindow) action.text = "${C.CANCEL()} · $percent%"
                                }
                            }
                        }
                        if (version == null) pack.download(root, progress) else JapaneseModels.download(root, version, progress)
                    }
                }
                busy.set(false)
                activity.runOnUiThread {
                    running = false
                    if (!content.isAttachedToWindow) return@runOnUiThread
                    refresh()
                    refreshMode()
                    if (result.isFailure) Toast.makeText(activity,
                        if (cancel.get()) C.CANCELLED()
                        else if (result.exceptionOrNull()?.message == "OCR_MODEL_STORAGE_LIMIT") W.MODEL_STORAGE_LIMIT()
                        else W.OCR_DOWNLOAD_FAILED(), Toast.LENGTH_LONG).show()
                }
            }
        }
        action.setOnClickListener { start(false) }
        remove.setOnClickListener { start(true) }
        refresh()
        panel.addAction(action)
        panel.addAction(remove, 8)
    }

    private fun addVision(activity: Activity, content: LinearLayout, vision: TextView, refresh: () -> Unit) {
        val store = ConfigStoreRegistry.store
        val modes = VisionMode.entries
        val names = listOf(W.VISION_ASSIST(), W.VISION_DIRECT(), W.VISION_HYBRID())
        fun selected() = modes.indexOf(ImageService.mode(store))
        fun revoke() { store.put(ConfigKeys.VISION_GRANT, ""); refresh() }
        content.addView(UiKit.sectionTitle(activity, W.VISION_TITLE()))
        val panel = content.actionCard()
        panel.addView(UiKit.paragraph(activity, W.VISION_HINT()))
        panel.addAction(UiKit.tonalButton(activity, names[selected()]).apply {
            setOnClickListener {
                ChoiceDialog.show(activity, W.VISION_TITLE(), names, selected(), W.VISION_HINT()) { i ->
                    if (i != selected()) {
                        revoke()
                        store.put(ConfigKeys.VISION_MODE, modes[i].name)
                        text = names[i]
                    }
                }
            }
        })
        val fields = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val custom = store.get(ConfigKeys.VISION_CUSTOM)
        panel.addView(UiKit.switchRow(activity, W.VISION_CUSTOM(), null, custom) {
            revoke()
            store.put(ConfigKeys.VISION_CUSTOM, it)
            fields.visibility = if (it) android.view.View.VISIBLE else android.view.View.GONE
        })
        val secret = UiKit.inputRow(activity, S.TRANSLATE_AI_API_KEY(), store.get(ConfigKeys.VISION_KEY),
            S.TRANSLATE_AI_API_KEY_HINT(), password = true) { revoke(); store.put(ConfigKeys.VISION_KEY, it) }
        fields.addView(UiKit.inputRow(activity, S.TRANSLATE_AI_BASE_URL(), store.get(ConfigKeys.VISION_BASE),
            "https://example.org/v1", singleLine = true) {
            revoke()
            store.put(ConfigKeys.VISION_KEY, "")
            (secret.getChildAt(1) as? android.widget.EditText)?.text?.clear()
            store.put(ConfigKeys.VISION_BASE, it)
        })
        fields.addView(UiKit.inputRow(activity, S.TRANSLATE_AI_MODEL(), store.get(ConfigKeys.VISION_MODEL),
            S.TRANSLATE_AI_MODEL_HINT(), singleLine = true) { revoke(); store.put(ConfigKeys.VISION_MODEL, it) })
        fields.addView(secret)
        fields.visibility = if (custom) android.view.View.VISIBLE else android.view.View.GONE
        panel.addView(fields)
        vision.setOnClickListener {
            if (ImageService.vision(store) != null) { revoke(); return@setOnClickListener }
            val cfg = ImageService.config(store) ?: return@setOnClickListener Toast.makeText(activity, W.VISION_SETUP(), Toast.LENGTH_LONG).show()
            val detail = "${names[selected()]}\n${cfg.url}\n${cfg.model}"
            ConfirmDialog.show(activity, W.MANGA_VISION(), "${W.MANGA_UPLOAD()}\n\n$detail") {
                if (ImageService.config(store)?.id == cfg.id) {
                    if (cfg.mode != VisionMode.ASSIST) store.put(ConfigKeys.MANGA_GRANT, "")
                    store.put(ConfigKeys.VISION_GRANT, cfg.id)
                    refresh()
                }
            }
        }
        panel.addAction(vision)
    }

    private fun addOptions(activity: Activity, content: LinearLayout, remote: TextView, refreshUploads: () -> Unit) {
        val store = ConfigStoreRegistry.store
        content.addView(UiKit.sectionTitle(activity, W.IMAGE_SERVICES()))
        val service = content.actionCard()
        service.addView(UiKit.paragraph(activity, W.MANGA_SETUP()))
        val token = UiKit.inputRow(activity, S.TRANSLATE_AI_API_KEY(), store.get(ConfigKeys.MANGA_TOKEN),
            "Bearer token", password = true) {
            store.put(ConfigKeys.MANGA_GRANT, "")
            store.put(ConfigKeys.MANGA_TOKEN, it)
            refreshUploads()
        }
        service.addView(UiKit.inputRow(activity, S.TRANSLATE_AI_BASE_URL(), store.get(ConfigKeys.MANGA_SERVER),
            "https://example.org", singleLine = true) {
            store.put(ConfigKeys.MANGA_GRANT, "")
            (token.getChildAt(1) as? android.widget.EditText)?.text?.clear()
            store.put(ConfigKeys.MANGA_SERVER, it)
            refreshUploads()
        })
        service.addView(token)
        fun grant() {
            val key = ConfigKeys.MANGA_GRANT
            val active = ImageService.server(store)
            if (active != null) {
                store.put(key, "")
                refreshUploads()
                return
            }
            val url = ImageService.endpoint(store.get(ConfigKeys.MANGA_SERVER))
            if (url == null || store.get(ConfigKeys.MANGA_TOKEN).isBlank()) {
                Toast.makeText(activity, W.MANGA_SETUP(), Toast.LENGTH_LONG).show()
                return
            }
            ConfirmDialog.show(activity, W.MANGA_REMOTE(), "${W.MANGA_UPLOAD()}\n\n$url") {
                if (ImageService.mode(store) != VisionMode.ASSIST) store.put(ConfigKeys.VISION_GRANT, "")
                store.put(key, url)
                refreshUploads()
            }
        }
        remote.setOnClickListener { grant() }
        refreshUploads()
        service.addAction(remote, 16)
        content.addView(UiKit.card(activity).apply {
            addView(UiKit.dangerButtonRow(activity, W.MANGA_CACHE()) {
                thread(name = "plp-manga-clear") {
                    val cleared = MangaCache(File(activity.cacheDir, MangaCache.DIRECTORY)).clear()
                    activity.runOnUiThread {
                        if (content.isAttachedToWindow) Toast.makeText(activity, if (cleared) C.CLEARED() else C.UNKNOWN_ERROR(), Toast.LENGTH_SHORT).show()
                    }
                }
            })
        })
    }

    private fun addReadingOptions(activity: Activity, content: LinearLayout) {
        val store = ConfigStoreRegistry.store
        content.addView(UiKit.sectionTitle(activity, W.IMAGE_READING()))
        val reading = content.actionCard()
        reading.addView(UiKit.switchRow(activity, W.MANGA_PREFETCH(), null, store.get(ConfigKeys.MANGA_PREFETCH)) {
            store.put(ConfigKeys.MANGA_PREFETCH, it)
        })
        val modes = listOf("auto", "horizontal", "vertical")
        val labels = listOf(W.MANGA_AUTO(), W.MANGA_HORIZONTAL(), W.MANGA_VERTICAL())
        fun selected() = modes.indexOf(store.get(ConfigKeys.MANGA_DIRECTION)).coerceAtLeast(0)
        reading.addAction(UiKit.tonalButton(activity, "${W.MANGA_LAYOUT()} · ${labels[selected()]}").apply {
            setOnClickListener {
                ChoiceDialog.show(activity, W.MANGA_LAYOUT(), labels, selected()) { which ->
                    store.put(ConfigKeys.MANGA_DIRECTION, modes[which])
                    text = "${W.MANGA_LAYOUT()} · ${labels[which]}"
                }
            }
        })
    }
}

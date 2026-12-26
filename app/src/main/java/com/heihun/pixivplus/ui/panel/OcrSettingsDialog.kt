package com.heihun.pixivplus.ui.panel

import android.app.Activity
import com.heihun.pixivplus.core.i18n.SettingsText as S
import android.widget.Toast
import com.heihun.pixivplus.core.i18n.CommonText as C
import com.heihun.pixivplus.core.i18n.WorkText as W
import com.heihun.pixivplus.core.imagetranslate.JapaneseModels
import com.heihun.pixivplus.core.imagetranslate.NarModels
import com.heihun.pixivplus.core.imagetranslate.ImageService
import com.heihun.pixivplus.core.imagetranslate.MangaCache
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.ui.UiKit
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

internal object OcrSettingsDialog {
    private val busy = AtomicBoolean()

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
            setPadding(pad, 0, pad, pad)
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
                store.put(ConfigKeys.VISION_GRANT, "")
                refreshUploads()
            }
        })
        content.addView(card)
        content.addView(UiKit.paragraph(activity, W.OCR_HINT()))
        modelControls(activity, content, root, cancel, false)
        content.addView(UiKit.switchRow(activity, W.NAR_TITLE(), W.NAR_HINT(), store.get(ConfigKeys.MANGA_NAR)) {
            store.put(ConfigKeys.MANGA_NAR, it)
        })
        modelControls(activity, content, root, cancel, true)
        addOptions(activity, content, remote, vision, ::refreshUploads)
        return content
    }

    private fun modelControls(activity: Activity, content: android.widget.LinearLayout, root: File,
                              cancel: AtomicBoolean, nar: Boolean) {
        val action = UiKit.filledButton(activity, if (nar) W.NAR_DOWNLOAD() else W.OCR_DOWNLOAD())
        val remove = UiKit.dangerTextButton(activity, if (nar) W.NAR_REMOVE() else W.OCR_REMOVE())
        fun refresh() {
            val partial = if (nar) NarModels.present(root) else JapaneseModels.hasFiles(root)
            action.text = if (nar) {
                if (NarModels.ready(root)) W.NAR_INSTALLED() else W.NAR_DOWNLOAD()
            } else when (JapaneseModels.version(root)) {
                JapaneseModels.BEST -> W.OCR_INSTALLED()
                JapaneseModels.FAST -> W.OCR_UPGRADE()
                else -> if (partial) W.OCR_PARTIAL() else W.OCR_DOWNLOAD()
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
                        if (nar) NarModels.remove(root) else JapaneseModels.remove(root)
                    } else {
                        var last = -1
                        val progress = { percent: Int ->
                            check(!cancel.get())
                            if (percent != last) {
                                last = percent
                                activity.runOnUiThread { action.text = "${C.CANCEL()} · $percent%" }
                            }
                        }
                        if (nar) NarModels.download(root, progress) else JapaneseModels.download(root, progress)
                    }
                }
                busy.set(false)
                activity.runOnUiThread {
                    running = false
                    if (!content.isAttachedToWindow) return@runOnUiThread
                    refresh()
                    if (result.isFailure) Toast.makeText(activity,
                        if (cancel.get()) C.CANCELLED() else W.OCR_DOWNLOAD_FAILED(), Toast.LENGTH_LONG).show()
                }
            }
        }
        action.setOnClickListener { start(false) }
        remove.setOnClickListener { start(true) }
        refresh()
        content.addView(action)
        content.addView(remove)
    }

    private fun addOptions(activity: Activity, content: android.widget.LinearLayout, remote: android.widget.TextView,
                           vision: android.widget.TextView, refreshUploads: () -> Unit) {
        val store = ConfigStoreRegistry.store
        content.addView(UiKit.sectionTitle(activity, W.MANGA_REMOTE()))
        content.addView(UiKit.paragraph(activity, W.MANGA_SETUP()))
        val token = UiKit.inputRow(activity, S.TRANSLATE_AI_API_KEY(), store.get(ConfigKeys.MANGA_TOKEN),
            "Bearer token", password = true) {
            store.put(ConfigKeys.MANGA_GRANT, "")
            store.put(ConfigKeys.MANGA_TOKEN, it)
            refreshUploads()
        }
        content.addView(UiKit.inputRow(activity, S.TRANSLATE_AI_BASE_URL(), store.get(ConfigKeys.MANGA_SERVER),
            "https://example.org", singleLine = true) {
            store.put(ConfigKeys.MANGA_GRANT, "")
            (token.getChildAt(1) as? android.widget.EditText)?.text?.clear()
            store.put(ConfigKeys.MANGA_SERVER, it)
            refreshUploads()
        })
        content.addView(token)
        fun grant(isVision: Boolean) {
            val key = if (isVision) ConfigKeys.VISION_GRANT else ConfigKeys.MANGA_GRANT
            val active = if (isVision) ImageService.vision(store) else ImageService.server(store)
            if (active != null) {
                store.put(key, "")
                refreshUploads()
                return
            }
            val url = if (isVision) ImageService.visionEndpoint(store) else ImageService.endpoint(store.get(ConfigKeys.MANGA_SERVER))
            if (url == null || (!isVision && store.get(ConfigKeys.MANGA_TOKEN).isBlank())) {
                Toast.makeText(activity, W.MANGA_SETUP(), Toast.LENGTH_LONG).show()
                return
            }
            val id = if (isVision) ImageService.visionId(store) ?: return else url
            val detail = if (isVision) "$url\n${store.get(ConfigKeys.TRANSLATE_AI_MODEL)}" else url
            ConfirmDialog.show(activity, if (isVision) W.MANGA_VISION() else W.MANGA_REMOTE(), "${W.MANGA_UPLOAD()}\n\n$detail") {
                store.put(key, id)
                refreshUploads()
            }
        }
        remote.setOnClickListener { grant(false) }
        vision.setOnClickListener { grant(true) }
        refreshUploads()
        content.addView(remote)
        content.addView(vision)
        content.addView(UiKit.switchRow(activity, W.MANGA_PREFETCH(), null, store.get(ConfigKeys.MANGA_PREFETCH)) {
            store.put(ConfigKeys.MANGA_PREFETCH, it)
        })
        val modes = listOf("auto", "horizontal", "vertical")
        val labels = listOf(W.MANGA_AUTO(), W.MANGA_HORIZONTAL(), W.MANGA_VERTICAL())
        fun selected() = modes.indexOf(store.get(ConfigKeys.MANGA_DIRECTION)).coerceAtLeast(0)
        content.addView(UiKit.tonalButton(activity, "${W.MANGA_LAYOUT()} · ${labels[selected()]}").apply {
            setOnClickListener {
                ChoiceDialog.show(activity, W.MANGA_LAYOUT(), labels, selected()) { which ->
                    store.put(ConfigKeys.MANGA_DIRECTION, modes[which])
                    text = "${W.MANGA_LAYOUT()} · ${labels[which]}"
                }
            }
        })
        content.addView(UiKit.dangerButtonRow(activity, W.MANGA_CACHE()) {
            thread(name = "plp-manga-clear") {
                val cleared = MangaCache(File(activity.cacheDir, "pixivplus-manga")).clear()
                activity.runOnUiThread {
                    if (content.isAttachedToWindow) Toast.makeText(activity, if (cleared) C.CLEARED() else C.UNKNOWN_ERROR(), Toast.LENGTH_SHORT).show()
                }
            }
        })
    }
}

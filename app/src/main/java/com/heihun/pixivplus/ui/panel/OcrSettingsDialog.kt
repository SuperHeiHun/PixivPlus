package com.heihun.pixivplus.ui.panel

import android.app.Activity
import com.heihun.pixivplus.core.i18n.SettingsText as S
import android.widget.Toast
import com.heihun.pixivplus.core.i18n.CommonText as C
import com.heihun.pixivplus.core.i18n.WorkText as W
import com.heihun.pixivplus.core.imagetranslate.JapaneseModels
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
            TranslationSettingsDialog.show(activity) {}
        })
        content.addView(card)
        content.addView(UiKit.paragraph(activity, W.OCR_HINT()))
        val action = UiKit.filledButton(activity, W.OCR_DOWNLOAD())
        val remove = UiKit.dangerTextButton(activity, W.OCR_REMOVE())
        fun refresh() {
            val partial = File(root, "tessdata").listFiles()?.any { it.extension == "traineddata" } == true
            action.text = when {
                JapaneseModels.ready(root) -> W.OCR_INSTALLED()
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
                    if (delete) JapaneseModels.remove(root) else {
                        var last = -1
                        JapaneseModels.download(root) { percent ->
                            check(!cancel.get())
                            if (percent != last) {
                                last = percent
                                activity.runOnUiThread { action.text = "${C.CANCEL()} · $percent%" }
                            }
                        }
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
        return content
    }
}

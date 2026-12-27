package com.heihun.pixivplus.feature.translate

import android.app.Activity
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.i18n.CommonText as C
import com.heihun.pixivplus.core.i18n.PanelText
import com.heihun.pixivplus.core.imagetranslate.ImageDiagnostics
import com.heihun.pixivplus.core.imagetranslate.ImageFailure
import com.heihun.pixivplus.core.i18n.WorkText as W
import com.heihun.pixivplus.core.task.TaskHandle
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.ui.UiKit
import java.lang.ref.WeakReference

/** Owned by the foreground reader only. Background prefetch never opens a window. */
internal class ImageTranslationDialogs {
    private var current: WeakReference<Dialog>? = null

    fun dismiss() {
        current?.get()?.dismiss()
        current = null
    }

    fun progress(activity: Activity, handle: TaskHandle, batch: MangaSession? = null,
                 isCurrent: () -> Boolean, cancel: () -> Unit) {
        dismiss()
        if (!ConfigStoreRegistry.store.get(ConfigKeys.IMAGE_PROGRESS_DIALOG)) return
        // Avoid flashing a window for pages already in the local cache.
        activity.window.decorView.postDelayed({
            if (!isCurrent() || handle.token.isCancelled || handle.record.state.terminal ||
                activity.isFinishing || activity.isDestroyed) return@postDelayed
            val dialog = UiKit.dialog(activity)
            val root = UiKit.dialogSurface(activity)
            root.addView(UiKit.dialogHeader(activity, if (batch == null) W.TRANSLATING() else handle.record.title, null) { dialog.dismiss() })
            val bar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
                isIndeterminate = true
                indeterminateTintList = android.content.res.ColorStateList.valueOf(UiKit.colors(activity).primary)
            }
            root.addView(bar, LinearLayout.LayoutParams(-1, -2).apply {
                val inset = UiKit.dp(activity, 24)
                setMargins(inset, 0, inset, 0)
            })
            val detail = UiKit.paragraph(activity, "").apply { gravity = Gravity.CENTER }
            root.addView(detail)
            footer(activity, root, UiKit.dangerTextButton(activity, W.IMAGE_CANCEL()).apply {
                setOnClickListener { if (isCurrent()) cancel() }
            }, UiKit.tonalButton(activity, W.IMAGE_HIDE()).apply { setOnClickListener { dialog.dismiss() } })
            if (!show(dialog, root)) return@postDelayed
            val tick = object : Runnable {
                override fun run() {
                    if (!dialog.isShowing || !isCurrent()) return
                    if (handle.token.isCancelled) { dialog.dismiss(); return }
                    val record = handle.record
                    val status = when {
                        batch != null -> W.IMAGE_PAGE(batch.processing + 1, batch.work.urls.size)
                        record.total > 0 -> W.IMAGE_REGION(record.done, record.total)
                        else -> W.IMAGE_RECOGNIZING()
                    }
                    if (detail.text != status) detail.text = status
                    detail.postDelayed(this, 300)
                }
            }
            dialog.setOnDismissListener { detail.removeCallbacks(tick) }
            tick.run()
        }, 300)
    }

    fun failure(activity: Activity, error: Throwable, page: Int, total: Int, task: String, retry: (() -> Unit)? = null) {
        dismiss()
        if (activity.isFinishing || activity.isDestroyed) return
        val stage = (error as? ImageFailure)?.stage ?: task
        val reason = ImageDiagnostics.hint(error) ?: if (stage.startsWith("OCR ·")) W.OCR_FAILURE() else W.MANGA_FAILURE(page)
        if (ConfigStoreRegistry.store.get(ConfigKeys.IMAGE_FAILURE_DIALOG)) {
            val dialog = UiKit.dialog(activity)
            val root = UiKit.dialogSurface(activity)
            root.addView(UiKit.dialogHeader(activity, W.IMAGE_FAILURE_TITLE(), null) { dialog.dismiss() })
            val details = "${W.IMAGE_FAILURE_CONTEXT(page, total, stage)}\n$reason\n\n${ImageDiagnostics.technical(error)}"
            val height = (activity.resources.configuration.screenHeightDp * .4f).toInt().coerceIn(80, 320)
            root.addView(UiKit.maxHeightScroll(activity, height).apply {
                addView(UiKit.paragraph(activity, details).apply { textSize = 15f; setTextIsSelectable(true) })
            })
            root.addView(UiKit.tonalButton(activity, W.IMAGE_COPY_ERROR()).apply {
                minHeight = UiKit.dp(activity, 48)
                setOnClickListener {
                    val copied = runCatching {
                        requireNotNull(activity.getSystemService(ClipboardManager::class.java))
                            .setPrimaryClip(ClipData.newPlainText(W.IMAGE_FAILURE_TITLE(), details))
                    }.isSuccess
                    Toast.makeText(activity, if (copied) PanelText.COPIED() else W.IMAGE_COPY_FAILED(), Toast.LENGTH_SHORT).show()
                }
            }, LinearLayout.LayoutParams(-1, -2).apply {
                val pad = UiKit.dp(activity, 16)
                setMargins(pad, pad / 2, pad, 0)
            })
            val close = UiKit.textButton(activity, C.CLOSE()).apply { setOnClickListener { dialog.dismiss() } }
            val again = retry?.let { action -> UiKit.filledButton(activity, W.IMAGE_RETRY()).apply {
                setOnClickListener { dialog.dismiss(); action() }
            } }
            footer(activity, root, close, again)
            if (show(dialog, root)) return
        }
        Toast.makeText(activity, reason, Toast.LENGTH_LONG).show()
    }

    private fun footer(activity: Activity, root: LinearLayout, left: TextView, right: TextView?) {
        root.addView(LinearLayout(activity).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            val pad = UiKit.dp(activity, 16)
            setPadding(pad, pad, pad, pad)
            listOfNotNull(left, right).forEachIndexed { index, button ->
                button.minHeight = UiKit.dp(activity, 48)
                button.setPadding(pad / 2, pad / 2, pad / 2, pad / 2)
                addView(button, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = index * pad })
            }
        })
    }

    private fun show(dialog: Dialog, root: LinearLayout): Boolean = try {
        dialog.setContentView(root)
        dialog.show()
        current = WeakReference(dialog)
        UiKit.applyDialogWidth(dialog, 0.9f, 400)
        UiKit.animateDialogIn(root)
        true
    } catch (_: WindowManager.BadTokenException) { false }
}

package com.heihun.pixivplus.ui.panel

import android.app.Activity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.heihun.pixivplus.core.i18n.CommonText as C
import com.heihun.pixivplus.core.i18n.PanelText as P
import com.heihun.pixivplus.core.i18n.WorkText as W
import com.heihun.pixivplus.core.imagetranslate.ModelStorage
import com.heihun.pixivplus.core.media.ModuleCache
import com.heihun.pixivplus.ui.UiKit

object CachePanel {
    private val executor = java.util.concurrent.Executors.newSingleThreadExecutor { task -> Thread(task, "plp-cache-clean").apply { isDaemon = true } }
    fun build(activity: Activity, body: LinearLayout) {
        val card = UiKit.card(activity)
        val size = UiKit.infoRow(activity, P.DISK_CACHE(), P.COUNTING_CACHE())
        card.addView(size)
        fun refresh() { executor.execute {
            val bytes = try { ModuleCache.size(activity.applicationContext) } catch (_: Exception) { 0L }
            activity.runOnUiThread { (size.getChildAt(1) as? TextView)?.text = android.text.format.Formatter.formatFileSize(activity, bytes) }
        } }
        card.addView(UiKit.paragraph(activity, P.CACHE_CLEAN_HINT()))
        card.addView(UiKit.filledButtonRow(activity, P.CACHE_CLEAN()) {
            ConfirmDialog.show(activity, P.CACHE_CLEAN(), P.CACHE_CONFIRM(), C.CLEAN()) {
                executor.execute {
                    val message = try {
                        val bytes = ModuleCache.clear(activity.applicationContext)
                        P.CACHE_CLEANED(android.text.format.Formatter.formatFileSize(activity, bytes))
                    } catch (t: Exception) { t.message ?: P.CACHE_CLEAN_FAILED() }
                    activity.runOnUiThread { Toast.makeText(activity, message, Toast.LENGTH_LONG).show(); refresh() }
                }
            }
        })
        body.addView(card)
        body.addView(UiKit.sectionTitle(activity, P.MODEL_MANAGEMENT()))
        val models = UiKit.card(activity)
        val modelSize = UiKit.infoRow(activity, P.MODEL_STORAGE(), P.COUNTING_CACHE())
        models.addView(modelSize)
        fun refreshModels() { executor.execute {
            val bytes = runCatching { ModelStorage.used(java.io.File(activity.noBackupFilesDir, "pixivplus-ocr")) }.getOrNull()
            activity.runOnUiThread {
                if (!body.isAttachedToWindow || activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                (modelSize.getChildAt(1) as? TextView)?.text = if (bytes == null) P.MODEL_STORAGE_FAILED()
                    else P.MODEL_STORAGE_USAGE(android.text.format.Formatter.formatFileSize(activity, bytes))
            }
        } }
        models.addView(UiKit.paragraph(activity, P.MODEL_MANAGEMENT_HINT()))
        models.addView(UiKit.menuRow(activity, W.IMAGE_MODELS(), W.MODELS_DIALOG_HINT()) {
            OcrSettingsDialog.manageModels(activity, body, changed = ::refreshModels)
        })
        models.addView(UiKit.divider(activity, 16, 16))
        models.addView(UiKit.menuRow(activity, W.RUNTIME_TITLE(), W.RUNTIME_DIALOG_HINT()) {
            OcrSettingsDialog.manageModels(activity, body, runtimes = true, changed = ::refreshModels)
        })
        body.addView(models)
        refreshModels()
        refresh()
    }
}

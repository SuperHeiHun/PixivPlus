package com.heihun.pixivplus.ui.panel

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import com.heihun.pixivplus.adapt.ResolveRegistry
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.Runtime
import com.heihun.pixivplus.core.backup.BackupManager
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.i18n.CommonText as C
import com.heihun.pixivplus.core.i18n.I18n
import com.heihun.pixivplus.core.i18n.PanelText as P
import com.heihun.pixivplus.core.log.LogExporter
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.log.LogExportPolicy
import com.heihun.pixivplus.ui.ActivityResultBridge
import com.heihun.pixivplus.ui.UiKit
import com.heihun.pixivplus.feature.ConfigurableFeature
import com.heihun.pixivplus.feature.FeatureDiagnostics
import com.heihun.pixivplus.feature.FeatureModule
import com.heihun.pixivplus.feature.FeatureRegistry

object DiagnosticsPanel {

    fun build(context: Context): View {
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        container.addView(UiKit.infoRow(context, P.HOST_VERSION(), "${Host.versionName} (${Host.versionCode})"))
        container.addView(UiKit.infoRow(context, P.MODULE_BUILD(), moduleBuildLabel()))
        container.addView(UiKit.infoRow(context, P.PROCESS(), processLabel()))
        container.addView(UiKit.infoRow(context, P.DATABASE(), Runtime.databasePath ?: P.DATABASE_STATUS()))
        container.addView(UiKit.infoRow(context, P.CONFIG(), Runtime.configOrNull()?.javaClass?.simpleName ?: C.NOT_READY()))
        container.addView(
            UiKit.infoRow(
                context,
                P.RESPONSES(),
                P.RESPONSE_COUNTS(com.heihun.pixivplus.core.net.PayloadProcessor.processedCount(), com.heihun.pixivplus.core.net.PayloadProcessor.filteredCount())
            )
        )

        if (Host.versionName == "6.208.0" && Host.versionCode == 71335L) {
            addFeatureDiagnostics(context, container)
        }
        container.addView(UiKit.divider(context, 16, 16))
        container.addView(UiKit.cardSectionTitle(context, P.ANCHORS()))
        val anchors = ResolveRegistry.all()
        if (anchors.isEmpty()) {
            container.addView(UiKit.infoRow(context, P.STATUS(), P.NOT_RESOLVED()))
        } else {
            for ((id, status) in anchors) {
                container.addView(
                    UiKit.infoRow(
                        context,
                        ResolveRegistry.description(id),
                        "${status.signature} [${status.via}]"
                    )
                )
            }
        }

        container.addView(UiKit.divider(context, 16, 16))
        container.addView(UiKit.cardSectionTitle(context, P.LOGS()))
        fun folderLabel(): String {
            val raw = Runtime.configOrNull()?.get(ConfigKeys.LOG_SAVE_FOLDER_URI).orEmpty()
            if (raw.isBlank()) return LogExportPolicy.DEFAULT_LOCATION
            return try {
                BackupManager.folderName(context, android.net.Uri.parse(raw)) ?: C.FOLDER_UNREADABLE()
            } catch (_: Exception) { C.FOLDER_UNREADABLE() }
        }
        val folderRow = UiKit.infoRow(context, P.LOG_FOLDER(), folderLabel())
        container.addView(folderRow)
        container.addView(UiKit.paragraph(context, P.LOG_FOLDER_HINT()))
        container.addView(UiKit.buttonRow(context, P.LOG_FOLDER_SELECT()) {
            val activity = context as? Activity ?: return@buttonRow
            ActivityResultBridge.pickFolder(activity) { resultActivity, uri ->
                if (uri != null) {
                    val store = Runtime.configOrNull()
                    if (store == null) toast(resultActivity, C.CONFIG_NOT_READY())
                    else {
                        store.put(ConfigKeys.LOG_SAVE_FOLDER_URI, uri.toString())
                        (folderRow.getChildAt(1) as? android.widget.TextView)?.text = folderLabel()
                        toast(resultActivity, C.FOLDER_SELECTED())
                    }
                }
            }
        })
        container.addView(UiKit.buttonRow(context, P.LOG_FOLDER_RESET()) {
            val store = Runtime.configOrNull()
            if (store == null) toast(context, C.CONFIG_NOT_READY())
            else {
                store.put(ConfigKeys.LOG_SAVE_FOLDER_URI, "")
                (folderRow.getChildAt(1) as? android.widget.TextView)?.text = folderLabel()
            }
        })
        container.addView(
            UiKit.filledButtonRow(context, P.EXPORT_LOGS()) {
                val path = LogExporter.export(context)
                if (path == null) {
                    toast(context, P.EXPORT_LOGS_FAILED())
                } else {
                    toast(context, P.EXPORTED(path))
                }
            }
        )
        container.addView(
            UiKit.buttonRow(context, P.COPY_LOGS()) {
                val text = ModuleLog.dump().takeLast(200).joinToString("\n")
                copyToClipboard(context, text)
                toast(context, P.COPIED())
            }
        )
        container.addView(
            UiKit.dangerButtonRow(context, P.CLEAR_LOGS()) {
                ModuleLog.clear()
                toast(context, C.CLEARED())
            }
        )
        return container
    }

    private fun addFeatureDiagnostics(context: Context, container: LinearLayout) {
        container.addView(UiKit.divider(context, 16, 16))
        container.addView(UiKit.cardSectionTitle(context, P.FEATURE_INJECTION()))
        container.addView(UiKit.paragraph(context, P.FEATURE_INJECTION_HINT()))
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val summary = UiKit.paragraph(context, "")
        container.addView(summary)
        fun refresh() {
            rows.removeAllViews()
            val features = FeatureRegistry.features().toList().map(FeatureDiagnosticReport::item)
                .sortedWith(compareByDescending<FeatureDiagnosticReport.Item> { it.rank }.thenBy { it.feature.id })
            summary.text = P.INJECTION_COUNTS(features.count { it.severity == 2 }, features.count { it.severity == 1 }, features.size)
            if (features.isEmpty()) rows.addView(UiKit.infoRow(context, P.STATUS(), P.INJECTION_NOT_ATTEMPTED()))
            features.forEach { item ->
                val feature = item.feature
                rows.addView(UiKit.menuRow(context, feature.displayName, "${feature.id}\n${enabledLabel(feature)}\n${item.status}") {
                    showFeatureDetail(context, feature)
                })
            }
        }
        container.addView(UiKit.buttonRow(context, P.INJECTION_REFRESH()) { refresh() })
        container.addView(UiKit.buttonRow(context, P.INJECTION_COPY()) {
            copyDiagnostic(context, reportHeader() + "\n\n" + FeatureRegistry.features().toList().joinToString("\n\n") { featureDetail(it) })
        })
        container.addView(rows)
        container.addView(UiKit.buttonRow(context, P.INJECTION_SAVE()) {
            saveReport(context, "features", reportHeader() + "\n\n" + FeatureRegistry.features().toList().joinToString("\n\n") { featureDetail(it) })
        })
        refresh()
    }

    private fun enabledLabel(feature: FeatureModule): String = try {
        val config = (feature as? ConfigurableFeature)?.diagnosticConfig()
        if (config == null) P.INJECTION_COMPOSITE()
        else "${config.first}: ${if (config.second) P.INJECTION_ENABLED() else C.DISABLED()}"
    } catch (_: Throwable) { C.NOT_READY() }

    private fun outcomeLabel(outcome: FeatureDiagnostics.Outcome): String = when (outcome) {
        FeatureDiagnostics.Outcome.RUNNING -> P.INJECTION_RUNNING()
        FeatureDiagnostics.Outcome.RETURNED -> P.INJECTION_RETURNED()
        FeatureDiagnostics.Outcome.WARNING -> P.INJECTION_WARNING()
        FeatureDiagnostics.Outcome.ERROR -> P.INJECTION_ERROR()
        FeatureDiagnostics.Outcome.THREW -> P.INJECTION_THREW()
    }

    private fun stageLabel(stage: FeatureDiagnostics.Stage): String = when (stage) {
        FeatureDiagnostics.Stage.INIT -> P.INJECTION_INIT()
        FeatureDiagnostics.Stage.HOOK -> P.INJECTION_HOOK()
        FeatureDiagnostics.Stage.RUNTIME -> P.INJECTION_RUNTIME()
        FeatureDiagnostics.Stage.CONFIG -> P.INJECTION_CONFIG()
        FeatureDiagnostics.Stage.LANGUAGE -> P.INJECTION_LANGUAGE()
    }

    private fun reportHeader(): String = "PixivPlus ${com.heihun.pixivplus.BuildConfig.VERSION_NAME} (${com.heihun.pixivplus.BuildConfig.VERSION_CODE}) / UID ${android.os.Process.myUid()}\n" +
        "${P.HOST_VERSION()}: ${Host.versionName} (${Host.versionCode})\n" +
        "${P.PROCESS()}: ${processLabel()} / PID ${android.os.Process.myPid()}\n${P.MODULE_BUILD()}: ${moduleBuildLabel()}\n${P.FEATURE_INJECTION_HINT()}"

    private fun featureDetail(feature: FeatureModule): String = buildString {
        append("${feature.displayName} [${feature.id}]\n${feature.javaClass.name}\n${P.CONFIG()}: ${enabledLabel(feature)}")
        append("\n${FeatureDiagnosticReport.item(feature).status}\n${FeatureDiagnosticReport.details(feature)}")
        val calls = FeatureDiagnostics.snapshot(feature.id).associateBy { it.stage }
        FeatureDiagnostics.Stage.entries.forEach { stage ->
            append("\n\n${stageLabel(stage)}: ")
            val call = calls[stage]
            if (call == null) {
                append(P.INJECTION_NOT_ATTEMPTED())
            } else {
                append(outcomeLabel(call.outcome))
                append("\n${I18n.dateTime(call.at)} / ${call.elapsedMs} ms / W=${call.warnings} E=${call.errors}")
                if (call.logs.isNotEmpty()) append("\n${call.logs.joinToString("\n")}")
                call.exception?.let { append("\n$it") }
            }
        }
    }

    private fun showFeatureDetail(context: Context, feature: FeatureModule) {
        val activity = context as? Activity ?: return
        val dialog = UiKit.dialog(activity)
        val root = UiKit.dialogSurface(context)
        root.addView(UiKit.dialogHeader(context, feature.displayName, null) { UiKit.dismissAnimated(dialog, root) })
        val text = reportHeader() + "\n\n" + featureDetail(feature)
        val height = (context.resources.displayMetrics.heightPixels / context.resources.displayMetrics.density - 240).toInt().coerceIn(120, 460)
        root.addView(UiKit.maxHeightScroll(context, height).apply {
            addView(UiKit.paragraph(context, text).apply { setTextIsSelectable(true) })
        })
        root.addView(UiKit.buttonRow(context, P.INJECTION_COPY()) {
            copyDiagnostic(context, text)
        })
        root.addView(UiKit.buttonRow(context, P.INJECTION_SAVE()) { saveReport(context, feature.id, text) })
        dialog.setContentView(root)
        dialog.show()
        UiKit.applyDialogWidth(dialog, 0.92f, 560)
        UiKit.animateDialogIn(root)
    }

    private fun copyDiagnostic(context: Context, text: String) {
        if (text.toByteArray(Charsets.UTF_8).size > 200_000) {
            toast(context, P.INJECTION_TOO_LONG())
            return
        }
        toast(context, if (copyToClipboard(context, text)) P.COPIED() else P.INJECTION_COPY_FAILED())
    }

    private fun saveReport(context: Context, id: String, text: String) {
        val activity = context as? Activity ?: return
        val safeId = id.filter { it.isLetterOrDigit() || it == '_' }.take(64)
        ActivityResultBridge.createTextDocument(activity, "pixivplus-$safeId-${System.currentTimeMillis()}.txt") { resultActivity, uri ->
            if (uri == null) return@createTextDocument
            Thread({
                val saved = try {
                    resultActivity.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                        output.write(text.toByteArray(Charsets.UTF_8))
                    } != null
                } catch (t: Exception) {
                    ModuleLog.w("DiagnosticsPanel", "saving diagnostics failed", t)
                    false
                }
                resultActivity.runOnUiThread { toast(resultActivity, if (saved) P.INJECTION_SAVED() else P.EXPORT_LOGS_FAILED()) }
            }, "plp-diagnostic-export").start()
        }
    }

    private fun processLabel(): String {
        val process = Host.processName.ifEmpty { C.UNKNOWN() }
        return if (Host.isMainProcess) P.MAIN_PROCESS(process) else P.CHILD_PROCESS(process)
    }

    /** 关于与诊断共用固定 UTC+8 构建日期；旧数字时间戳也不跟随手机时区。 */
    fun moduleBuildLabel(): String {
        return try {
            val raw = com.heihun.pixivplus.BuildConfig.BUILD_FINGERPRINT
            val ts = raw.toLongOrNull() ?: return "$raw\n${com.heihun.pixivplus.BuildConfig.BUILD_DATE}"
            val time = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd_HH:mm:ss", java.util.Locale.ROOT)
                .withZone(java.time.ZoneOffset.ofHours(8))
                .format(java.time.Instant.ofEpochMilli(ts))
            "$time ($raw)"
        } catch (_: Throwable) {
            C.UNKNOWN()
        }
    }

    private fun copyToClipboard(context: Context, text: String): Boolean {
        return try {
            val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
            manager.setPrimaryClip(ClipData.newPlainText("PixivPlus", text))
            true
        } catch (t: Throwable) {
            ModuleLog.e("DiagnosticsPanel", "copy failed", t)
            false
        }
    }

    private fun toast(context: Context, message: String) {
        try {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        } catch (_: Throwable) {
        }
    }
}

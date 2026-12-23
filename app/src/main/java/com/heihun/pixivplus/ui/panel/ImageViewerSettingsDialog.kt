package com.heihun.pixivplus.ui.panel

import android.app.Activity
import android.widget.LinearLayout
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.i18n.SettingsText as S
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.ui.UiKit

internal object ImageViewerSettingsDialog {
    fun showZoom(activity: Activity) = show(activity, S.IMAGE_ZOOM_MAX()) { content ->
        val store = ConfigStoreRegistry.store
        content.addView(UiKit.inputRow(activity, S.IMAGE_ZOOM_MAX(), store.get(ConfigKeys.IMAGE_ZOOM_MAX),
            S.IMAGE_ZOOM_MAX_HINT(), singleLine = true) { value -> store.put(ConfigKeys.IMAGE_ZOOM_MAX, value) })
    }

    fun showNetwork(activity: Activity) = show(activity, S.UGOIRA_NETWORK()) { content ->
        val store = ConfigStoreRegistry.store
        content.addView(UiKit.switchRow(activity, S.UGOIRA_WIFI(), S.UGOIRA_NETWORK_HINT(),
            store.get(ConfigKeys.UGOIRA_AUTO_WIFI)) { store.put(ConfigKeys.UGOIRA_AUTO_WIFI, it) })
        content.addView(UiKit.divider(activity, 16, 16))
        content.addView(UiKit.switchRow(activity, S.UGOIRA_MOBILE(), S.UGOIRA_NETWORK_HINT(),
            store.get(ConfigKeys.UGOIRA_AUTO_MOBILE)) { store.put(ConfigKeys.UGOIRA_AUTO_MOBILE, it) })
        content.addView(UiKit.divider(activity, 16, 16))
        content.addView(UiKit.switchRow(activity, S.UGOIRA_PRELOAD(), S.UGOIRA_PRELOAD_HINT(),
            store.get(ConfigKeys.UGOIRA_PRELOAD)) { store.put(ConfigKeys.UGOIRA_PRELOAD, it) })
    }

    private fun show(activity: Activity, title: String, build: (LinearLayout) -> Unit) {
        val dialog = UiKit.dialog(activity)
        val root = UiKit.dialogSurface(activity)
        root.addView(UiKit.dialogHeader(activity, title, null) { UiKit.dismissAnimated(dialog, root) })
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(activity, 16), 0, UiKit.dp(activity, 16), UiKit.dp(activity, 16))
        }
        build(content)
        root.addView(UiKit.maxHeightScroll(activity, 400).apply { addView(content) })
        dialog.setContentView(root)
        dialog.show()
        UiKit.applyDialogWidth(dialog, 0.92f, 520)
        UiKit.animateDialogIn(root)
    }

    fun showCache(activity: Activity) = show(activity, S.UGOIRA_CACHE()) { content ->
        val store = ConfigStoreRegistry.store
        content.addView(UiKit.inputRow(activity, S.UGOIRA_CACHE_MINUTES(), store.get(ConfigKeys.UGOIRA_CACHE_MINUTES),
            S.UGOIRA_CACHE_DURATION_HINT(), singleLine = true) { store.put(ConfigKeys.UGOIRA_CACHE_MINUTES, it) })
    }
}

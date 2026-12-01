package com.heihun.pixivplus.ui.panel

import android.app.Activity
import android.view.ViewGroup
import android.widget.LinearLayout
import com.heihun.pixivplus.core.i18n.InteractionText as I
import com.heihun.pixivplus.core.i18n.Text
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.feature.confirm.InteractionAction
import com.heihun.pixivplus.ui.UiKit

internal object InteractionConfirmPanel {
    fun show(activity: Activity, onChanged: () -> Unit) {
        val store = ConfigStoreRegistry.store
        val dialog = UiKit.dialog(activity)
        val root = UiKit.dialogSurface(activity)
        root.addView(UiKit.dialogHeader(activity, I.OPTIONS(), I.OPTIONS_HINT()) {
            UiKit.dismissAnimated(dialog, root)
        })
        root.addView(UiKit.divider(activity))
        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        for (action in InteractionAction.entries) {
            list.addView(UiKit.switchRow(activity, Text(action.textKey)(), null, store.get(action.configKey)) {
                store.put(action.configKey, it)
                onChanged()
            })
        }
        root.addView(UiKit.maxHeightScroll(activity, 420).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addView(list)
        })
        dialog.setContentView(root)
        dialog.show()
        UiKit.applyDialogWidth(dialog, 0.9f, 460)
        UiKit.animateDialogIn(root)
    }
}

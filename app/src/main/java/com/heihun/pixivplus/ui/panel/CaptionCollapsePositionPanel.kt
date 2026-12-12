package com.heihun.pixivplus.ui.panel

import android.app.Activity
import android.content.res.ColorStateList
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.i18n.SettingsText as S
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.ui.UiKit

/** 与互动确认共用弹窗结构；位置为互斥单选，不修改收起开关。 */
internal object CaptionCollapsePositionPanel {
    fun show(activity: Activity, onChanged: () -> Unit) {
        val store = ConfigStoreRegistry.store
        val dialog = UiKit.dialog(activity)
        val root = UiKit.dialogSurface(activity)
        root.addView(UiKit.dialogHeader(activity, S.CAPTION_COLLAPSE_POSITION(), S.CAPTION_COLLAPSE_POSITION_HINT()) {
            UiKit.dismissAnimated(dialog, root)
        })
        root.addView(UiKit.divider(activity))
        val palette = UiKit.colors(activity)
        val options = listOf("top" to S.CAPTION_COLLAPSE_TOP(), "bottom" to S.CAPTION_COLLAPSE_BOTTOM())
        val list = RadioGroup(activity).apply { orientation = RadioGroup.VERTICAL }
        val values = HashMap<Int, String>()
        for ((value, label) in options) {
            val radio = RadioButton(activity).apply {
                id = View.generateViewId()
                text = label
                textSize = 16f
                setTextColor(palette.onSurface)
                buttonTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(palette.primary, palette.onSurfaceVariant))
                minHeight = UiKit.dp(activity, 64)
                setPadding(UiKit.dp(activity, 16), UiKit.dp(activity, 10), UiKit.dp(activity, 16), UiKit.dp(activity, 10))
                layoutParams = RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            values[radio.id] = value
            list.addView(radio)
            if (store.get(ConfigKeys.CAPTION_COLLAPSE_POSITION) == value) list.check(radio.id)
        }
        list.setOnCheckedChangeListener { _, id ->
            values[id]?.let { value ->
                store.put(ConfigKeys.CAPTION_COLLAPSE_POSITION, value)
                onChanged()
            }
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

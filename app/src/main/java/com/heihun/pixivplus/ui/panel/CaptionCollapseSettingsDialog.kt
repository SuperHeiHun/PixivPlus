package com.heihun.pixivplus.ui.panel

import android.app.Activity
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import com.heihun.pixivplus.core.config.CaptionPreviewLines
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.i18n.CommonText as C
import com.heihun.pixivplus.core.i18n.SettingsText as S
import com.heihun.pixivplus.ui.UiKit
import com.heihun.pixivplus.feature.ConfigStoreRegistry

/** 从简介收起开关行内打开；位置仍复用原单选弹窗，行数在保存时写入。 */
internal object CaptionCollapseSettingsDialog {
    fun show(activity: Activity, onChanged: () -> Unit) {
        val store = ConfigStoreRegistry.store
        val dialog = UiKit.dialog(activity)
        val root = UiKit.dialogSurface(activity)
        root.addView(UiKit.dialogHeader(activity, S.CAPTION_COLLAPSE_SETTINGS(), null) { UiKit.dismissAnimated(dialog, root) })
        root.addView(UiKit.divider(activity))
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(activity, 20), UiKit.dp(activity, 12), UiKit.dp(activity, 20), UiKit.dp(activity, 12))
        }
        fun positionLabel() = if (store.get(ConfigKeys.CAPTION_COLLAPSE_POSITION) == "top")
            S.CAPTION_COLLAPSE_TOP() else S.CAPTION_COLLAPSE_BOTTOM()
        val positionRow = UiKit.selectRow(activity, S.CAPTION_COLLAPSE_POSITION(), positionLabel()) { }
        positionRow.setOnClickListener {
            CaptionCollapsePositionPanel.show(activity) {
                val texts = (positionRow as? ViewGroup)?.getChildAt(0) as? ViewGroup
                (texts?.getChildAt(1) as? android.widget.TextView)?.text = positionLabel()
                onChanged()
            }
        }
        content.addView(positionRow)
        content.addView(UiKit.divider(activity))
        content.addView(UiKit.cardSectionTitle(activity, S.CAPTION_COLLAPSE_LINES()))
        content.addView(UiKit.paragraph(activity, S.CAPTION_COLLAPSE_LINES_HINT()))
        val field = UiKit.inputField(activity, store.get(ConfigKeys.CAPTION_COLLAPSE_LINES),
            CaptionPreviewLines.DEFAULT.toString(), numeric = true, onChanged = {})
        content.addView(field)
        root.addView(content)
        val footer = LinearLayout(activity).apply {
            gravity = Gravity.END
            setPadding(UiKit.dp(activity, 16), UiKit.dp(activity, 8), UiKit.dp(activity, 16), UiKit.dp(activity, 12))
        }
        footer.addView(UiKit.textButton(activity, S.CAPTION_COLLAPSE_LINES_RESET()).apply {
            setOnClickListener { field.setText(CaptionPreviewLines.DEFAULT.toString()) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(activity, 40)))
        footer.addView(UiKit.filledButton(activity, C.SAVE()).apply {
            setOnClickListener {
                val value = CaptionPreviewLines.parse(field.text.toString())
                if (value == null) field.error = S.CAPTION_COLLAPSE_LINES_ERROR()
                else {
                    store.put(ConfigKeys.CAPTION_COLLAPSE_LINES, value.toString())
                    onChanged()
                    UiKit.dismissAnimated(dialog, root)
                }
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, UiKit.dp(activity, 40)))
        root.addView(footer)
        dialog.setContentView(root)
        dialog.show()
        UiKit.applyDialogWidth(dialog, 0.92f, 520)
        UiKit.animateDialogIn(root)
    }
}

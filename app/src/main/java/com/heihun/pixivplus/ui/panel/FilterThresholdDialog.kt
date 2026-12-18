package com.heihun.pixivplus.ui.panel

import android.app.Activity
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.Toast
import com.heihun.pixivplus.core.config.FilterThreshold
import com.heihun.pixivplus.core.i18n.CommonText as C
import com.heihun.pixivplus.core.i18n.SettingsText as S
import com.heihun.pixivplus.ui.UiKit

/** Numeric minimum used by the local work filter. */
internal object FilterThresholdDialog {
    fun show(activity: Activity, title: String, initial: String, onSave: (String) -> Unit) {
        val dialog = UiKit.dialog(activity)
        val root = UiKit.dialogSurface(activity)
        root.addView(UiKit.dialogHeader(activity, title, S.FILTER_THRESHOLD_HINT()) {
            UiKit.dismissAnimated(dialog, root)
        })
        root.addView(UiKit.divider(activity))

        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(activity, 20), UiKit.dp(activity, 16),
                UiKit.dp(activity, 20), UiKit.dp(activity, 16))
        }
        val field = UiKit.inputField(activity, initial, "0", numeric = true, singleLine = true) { }
        content.addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(content)
        root.addView(UiKit.divider(activity))

        val footer = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(UiKit.dp(activity, 16), UiKit.dp(activity, 8),
                UiKit.dp(activity, 16), UiKit.dp(activity, 12))
        }
        footer.addView(UiKit.textButton(activity, C.CANCEL()).apply {
            setOnClickListener { UiKit.dismissAnimated(dialog, root) }
        })
        footer.addView(UiKit.filledButton(activity, C.SAVE()).apply {
            setOnClickListener {
                val raw = field.text.toString().trim()
                val number = if (raw.isEmpty()) 0L else raw.toLongOrNull()
                if (number == null || number < 0L) {
                    field.error = S.FILTER_THRESHOLD_INVALID()
                    return@setOnClickListener
                }
                UiKit.dismissAnimated(dialog, root) { onSave(FilterThreshold.normalize(number.toString())) }
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
            UiKit.dp(activity, 40)).apply { marginStart = UiKit.dp(activity, 8) })
        root.addView(footer)

        dialog.setContentView(root)
        dialog.show()
        UiKit.applyDialogWidth(dialog, 0.92f, 520)
        UiKit.animateDialogIn(root)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        field.requestFocus()
    }
}

package com.heihun.pixivplus.ui.panel

import android.app.Activity
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.heihun.pixivplus.core.i18n.CommonText as C
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.ui.UiKit
import com.heihun.pixivplus.ui.theme.Md3

/** 通用二次确认弹窗。 */
object ConfirmDialog {

    private const val TAG = "ConfirmDialog"

    fun show(
        activity: Activity,
        title: String,
        message: String,
        confirmLabel: String = C.CONFIRM(),
        danger: Boolean = false,
        onDismiss: (() -> Unit)? = null,
        selectableMessage: Boolean = false,
        auxiliaryLabel: String? = null,
        onAuxiliary: (() -> Unit)? = null,
        onConfirm: () -> Unit
    ): Boolean {
        try {
            val dialog = UiKit.dialog(activity)
            if (onDismiss != null) dialog.setOnDismissListener { onDismiss() }
            val palette = UiKit.colors(activity)
            val root = UiKit.dialogSurface(activity)

            root.addView(UiKit.dialogHeader(activity, title, null) { UiKit.dismissAnimated(dialog, root) })
            root.addView(UiKit.divider(activity))
            // 长文案（如备份恢复确认）限高滚动，避免弹窗被撑满整屏。
            val messageScroll = UiKit.maxHeightScroll(activity, 320).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            messageScroll.addView(TextView(activity).apply {
                text = message
                setTextIsSelectable(selectableMessage)
                textSize = 14f
                setTextColor(palette.onSurfaceVariant)
                typeface = Md3.regular
                setLineSpacing(UiKit.dp(activity, 2).toFloat(), 1f)
                setPadding(
                    UiKit.dp(activity, 24),
                    UiKit.dp(activity, 16),
                    UiKit.dp(activity, 24),
                    UiKit.dp(activity, 16)
                )
            })
            root.addView(messageScroll)

            root.addView(UiKit.divider(activity))
            val footer = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setPadding(
                    UiKit.dp(activity, 16),
                    UiKit.dp(activity, 8),
                    UiKit.dp(activity, 16),
                    UiKit.dp(activity, 12)
                )
            }
            val cancel = UiKit.textButton(activity, C.CANCEL()).apply {
                setOnClickListener { UiKit.dismissAnimated(dialog, root) }
            }
            if (auxiliaryLabel != null && onAuxiliary != null) {
                footer.addView(UiKit.textButton(activity, auxiliaryLabel).apply {
                    setOnClickListener { onAuxiliary() }
                }, LinearLayout.LayoutParams(0, UiKit.dp(activity, 48), 1f))
            }
            val confirm = (if (danger) {
                UiKit.dangerTextButton(activity, confirmLabel)
            } else {
                UiKit.filledButton(activity, confirmLabel)
            }).apply {
                setOnClickListener {
                    isEnabled = false
                    UiKit.dismissAnimated(dialog, root) { onConfirm() }
                }
            }
            footer.addView(
                cancel,
                LinearLayout.LayoutParams(
                    if (auxiliaryLabel != null) 0 else ViewGroup.LayoutParams.WRAP_CONTENT,
                    UiKit.dp(activity, if (auxiliaryLabel != null) 48 else 40),
                    if (auxiliaryLabel != null) 1f else 0f
                )
            )
            footer.addView(
                confirm,
                LinearLayout.LayoutParams(
                    if (auxiliaryLabel != null) 0 else ViewGroup.LayoutParams.WRAP_CONTENT,
                    UiKit.dp(activity, if (auxiliaryLabel != null) 48 else 40),
                    if (auxiliaryLabel != null) 1f else 0f
                ).apply {
                    marginStart = UiKit.dp(activity, 8)
                }
            )
            root.addView(footer)

            dialog.setContentView(root)
            dialog.show()
            UiKit.applyDialogWidth(dialog, 0.9f, 460)
            UiKit.animateDialogIn(root)
            ModuleLog.i(TAG, "confirm shown: $title")
            return true
        } catch (t: Throwable) {
            ModuleLog.e(TAG, "show failed", t)
            return false
        }
    }
}

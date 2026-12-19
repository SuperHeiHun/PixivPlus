package com.heihun.pixivplus.ui.panel

import android.app.Activity
import android.app.Dialog
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import com.heihun.pixivplus.core.Runtime
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.i18n.SettingsText as S
import com.heihun.pixivplus.core.navigation.IdJumpPolicy
import com.heihun.pixivplus.core.util.ForegroundActivityTracker
import com.heihun.pixivplus.ui.LinkNavigator
import com.heihun.pixivplus.ui.UiKit
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** 两个入口共用同一弹窗；返回/关闭不跳转，普通 ID 跳转不授予作者过滤豁免。 */
internal object IdJumpDialog {
    private val dialogs = WeakHashMap<Activity, WeakReference<Dialog>>()

    fun show(activity: Activity) {
        if (!ForegroundActivityTracker.isResumed(activity) || dialogs[activity]?.get()?.isShowing == true) return
        val dialog = UiKit.dialog(activity)
        val root = UiKit.dialogSurface(activity)
        var selected = savedType()
        var submitting = false
        fun label(type: IdJumpPolicy.Type) = when (type) {
            IdJumpPolicy.Type.AUTHOR -> S.ID_JUMP_AUTHOR()
            IdJumpPolicy.Type.ILLUST -> S.ID_JUMP_ILLUST()
            IdJumpPolicy.Type.NOVEL -> S.ID_JUMP_NOVEL()
        }
        root.addView(UiKit.dialogHeader(activity, S.ID_JUMP(), S.ID_JUMP_HINT()) {
            UiKit.dismissAnimated(dialog, root)
        })
        root.addView(UiKit.divider(activity))
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(activity, 20), UiKit.dp(activity, 8), UiKit.dp(activity, 20), UiKit.dp(activity, 12))
        }
        val typeRow = UiKit.selectRow(activity, S.ID_JUMP_TYPE(), label(selected)) { }
        val field = UiKit.inputField(activity, "", label(selected), numeric = true) { }
        field.contentDescription = S.ID_JUMP_INPUT()
        field.imeOptions = EditorInfo.IME_ACTION_GO
        fun submit() {
            if (submitting || !dialog.isShowing || !ForegroundActivityTracker.isResumed(activity)) return
            val link = IdJumpPolicy.link(selected, field.text.toString())
            if (link == null) { field.error = S.ID_JUMP_ERROR(); return }
            submitting = true
            // 不等待退场动画，防止动画回调在用户切到其他页面后发出旧跳转。
            dialog.dismiss()
            LinkNavigator.dispatch(activity, link, isCurrent = { ForegroundActivityTracker.isResumed(activity) })
        }
        typeRow.setOnClickListener {
            ChoiceDialog.show(activity, S.ID_JUMP_TYPE(), IdJumpPolicy.Type.entries.map(::label), selected.ordinal) { index ->
                if (!dialog.isShowing || !ForegroundActivityTracker.isResumed(activity)) return@show
                val chosen = IdJumpPolicy.Type.entries.getOrNull(index) ?: return@show
                selected = chosen
                saveType(chosen)
                val texts = (typeRow as? android.view.ViewGroup)?.getChildAt(0) as? android.view.ViewGroup
                (texts?.getChildAt(1) as? android.widget.TextView)?.text = label(selected)
                field.hint = label(selected)
                field.error = null
            }
        }
        field.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_GO) { submit(); true } else false
        }
        content.addView(typeRow)
        content.addView(field)
        root.addView(content)
        root.addView(UiKit.filledButtonRow(activity, S.ID_JUMP_OPEN()) { submit() })
        dialogs[activity] = WeakReference(dialog)
        dialog.setOnDismissListener { if (dialogs[activity]?.get() === dialog) dialogs.remove(activity) }
        dialog.setContentView(root)
        dialog.show()
        UiKit.applyDialogWidth(dialog, 0.92f, 520)
        UiKit.animateDialogIn(root)
    }

    private fun savedType(): IdJumpPolicy.Type = try {
        IdJumpPolicy.typeFromKey(Runtime.configOrNull()?.get(ConfigKeys.ID_JUMP_TYPE))
    } catch (_: Throwable) {
        IdJumpPolicy.Type.AUTHOR
    }

    private fun saveType(type: IdJumpPolicy.Type) {
        try {
            Runtime.configOrNull()?.put(ConfigKeys.ID_JUMP_TYPE, type.key)
        } catch (_: Throwable) {
        }
    }
}

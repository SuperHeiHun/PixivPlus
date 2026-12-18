package com.heihun.pixivplus.ui.panel

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.heihun.pixivplus.core.net.SearchSupplementRate
import com.heihun.pixivplus.core.i18n.CommonText as C
import com.heihun.pixivplus.core.i18n.SettingsText as S
import com.heihun.pixivplus.ui.UiKit

internal object FilterSearchRateDialog {
    fun show(activity: Activity, initialValue: String, initialUnit: String, onSave: (String, String) -> Unit) {
        val dialog = UiKit.dialog(activity)
        val root = UiKit.dialogSurface(activity)
        root.addView(UiKit.dialogHeader(activity, S.FILTER_SEARCH_RATE(), S.FILTER_SEARCH_RATE_HINT()) {
            UiKit.dismissAnimated(dialog, root)
        })
        root.addView(UiKit.divider(activity))

        var selectedUnit = SearchSupplementRate.normalizeUnit(initialUnit)
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(activity, 20), UiKit.dp(activity, 16),
                UiKit.dp(activity, 20), UiKit.dp(activity, 12))
        }
        val field = UiKit.inputField(activity, SearchSupplementRate.normalizeAmount(initialValue, selectedUnit),
            "1", numeric = true, singleLine = true) { }
        content.addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT))

        var unitRow: View? = null
        fun unitLabel(unit: String) = if (unit == SearchSupplementRate.MINUTES)
            S.FILTER_SEARCH_RATE_MINUTES() else if (unit == SearchSupplementRate.PER_SECOND)
            S.FILTER_SEARCH_RATE_PER_SECOND() else S.FILTER_SEARCH_RATE_SECONDS()
        val row = UiKit.selectRow(activity, S.FILTER_SEARCH_RATE_UNIT(), unitLabel(selectedUnit)) {
            ChoiceDialog.show(activity, S.FILTER_SEARCH_RATE_UNIT(),
                listOf(S.FILTER_SEARCH_RATE_SECONDS(), S.FILTER_SEARCH_RATE_MINUTES(), S.FILTER_SEARCH_RATE_PER_SECOND()),
                when (selectedUnit) {
                    SearchSupplementRate.MINUTES -> 1
                    SearchSupplementRate.PER_SECOND -> 2
                    else -> 0
                }) { index ->
                selectedUnit = when (index) {
                    1 -> SearchSupplementRate.MINUTES
                    2 -> SearchSupplementRate.PER_SECOND
                    else -> SearchSupplementRate.SECONDS
                }
                field.setText(SearchSupplementRate.normalizeAmount(field.text.toString(), selectedUnit))
                val texts = (unitRow as? ViewGroup)?.getChildAt(0) as? ViewGroup
                (texts?.getChildAt(1) as? TextView)?.text = unitLabel(selectedUnit)
            }
        }
        unitRow = row
        content.addView(row)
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
                val number = raw.toLongOrNull()
                if (number == null || number < 1L) {
                    field.error = S.FILTER_SEARCH_RATE_INVALID()
                    return@setOnClickListener
                }
                UiKit.dismissAnimated(dialog, root) {
                    onSave(SearchSupplementRate.normalizeAmount(raw, selectedUnit), selectedUnit)
                }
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

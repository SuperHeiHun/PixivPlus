package com.heihun.pixivplus.ui.panel

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.heihun.pixivplus.core.i18n.SettingsText as S
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.feature.menuorder.MenuOrderCatalog
import com.heihun.pixivplus.feature.menuorder.MenuOrderPolicy
import com.heihun.pixivplus.feature.menuorder.MenuPage
import com.heihun.pixivplus.ui.UiKit
import com.heihun.pixivplus.ui.theme.Md3

/** Fixed page segments, scrollable reorder list; matches SlimPanel and existing settings dialogs. */
internal object MenuOrderSettingsDialog {
    fun show(activity: Activity) {
        val store = ConfigStoreRegistry.store
        val palette = UiKit.colors(activity)
        val dialog = UiKit.dialog(activity)
        val root = UiKit.dialogSurface(activity)
        root.addView(UiKit.dialogHeader(activity, S.MENU_ORDER(), null) { UiKit.dismissAnimated(dialog, root) })
        val tabs = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(UiKit.dp(activity, 12), 0, UiKit.dp(activity, 12), UiKit.dp(activity, 8))
        }
        root.addView(tabs)
        val height = (activity.resources.displayMetrics.heightPixels / activity.resources.displayMetrics.density * 0.58f)
            .toInt().coerceAtMost(520)
        val scroll = UiKit.maxHeightScroll(activity, height)
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(activity, 16), 0, UiKit.dp(activity, 16), UiKit.dp(activity, 16))
        }
        scroll.addView(body)
        root.addView(scroll)
        var page = MenuPage.ILLUST
        val buttons = LinkedHashMap<MenuPage, TextView>()
        var generation = 0
        fun render(restoreY: Int = 0) {
            val token = ++generation
            buttons.forEach { (tab, button) ->
                val selected = tab == page
                button.isSelected = selected
                button.setTextColor(if (selected) palette.onPrimaryContainer else palette.onSurfaceVariant)
                button.typeface = if (selected) Md3.medium else Md3.regular
                button.background = RippleDrawable(ColorStateList.valueOf(UiKit.withAlpha(palette.primary, 30)),
                    UiKit.rounded(activity, if (selected) palette.primaryContainer else palette.surfaceContainerLow, 12), null)
            }
            body.removeAllViews()
            body.addView(UiKit.paragraph(activity, S.MENU_ORDER_INSTRUCTIONS()))
            body.addView(UiKit.textButton(activity, S.MENU_ORDER_RESET()).apply {
                setOnClickListener { store.put(page.key, ""); render() }
            })
            val catalog = MenuOrderCatalog.items(page)
            val order = MenuOrderPolicy.complete(store.get(page.key), catalog.map { it.key })
            val byKey = catalog.associateBy { it.key }
            order.forEachIndexed { index, key ->
                val label = byKey.getValue(key).title(activity)
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = UiKit.dp(activity, 56)
                }
                row.addView(TextView(activity).apply {
                    text = label
                    textSize = 14f
                    typeface = Md3.regular
                    setTextColor(palette.onSurface)
                    setPadding(UiKit.dp(activity, 8), UiKit.dp(activity, 8), UiKit.dp(activity, 8), UiKit.dp(activity, 8))
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                for (offset in listOf(-1, 1)) {
                    val action = if (offset < 0) S.MENU_ORDER_UP() else S.MENU_ORDER_DOWN()
                    row.addView(UiKit.textButton(activity, if (offset < 0) "↑" else "↓").apply {
                        contentDescription = "$label · $action"
                        isEnabled = index + offset in order.indices
                        alpha = if (isEnabled) 1f else 0.38f
                        setOnClickListener {
                            val y = scroll.scrollY
                            store.put(page.key, MenuOrderPolicy.move(order, key, offset).joinToString(","))
                            render(y)
                        }
                    }, LinearLayout.LayoutParams(UiKit.dp(activity, 48), UiKit.dp(activity, 48)))
                }
                body.addView(row)
                if (index < order.lastIndex) body.addView(UiKit.divider(activity, 8, 8))
            }
            scroll.post { if (generation == token) scroll.scrollTo(0, restoreY) }
        }
        for (tab in MenuPage.entries) {
            val button = UiKit.textButton(activity, tab.label()).apply {
                maxLines = 2
                setPadding(UiKit.dp(activity, 4), 0, UiKit.dp(activity, 4), 0)
                setOnClickListener { if (page != tab) { page = tab; render() } }
            }
            buttons[tab] = button
            tabs.addView(button, LinearLayout.LayoutParams(0, UiKit.dp(activity, 52), 1f).apply {
                marginStart = UiKit.dp(activity, 2); marginEnd = UiKit.dp(activity, 2)
            })
        }
        render()
        dialog.setContentView(root)
        dialog.show()
        UiKit.applyDialogWidth(dialog, 0.92f, 520)
        UiKit.animateDialogIn(root)
    }
}

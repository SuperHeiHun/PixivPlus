package com.heihun.pixivplus.ui.panel

import android.app.Activity
import android.content.ClipData
import android.os.Bundle
import android.content.res.ColorStateList
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.DragEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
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
        var stopDrag: () -> Unit = {}
        fun render(restoreY: Int = 0) {
            stopDrag()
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
            val rows = LinkedHashMap<String, View>()
            val session = Any()
            val dragPage = page
            var draggedKey: String? = null
            var pointerY = 0f
            var inside = false
            var destination = 0
            fun updateTarget() {
                val key = draggedKey ?: return
                val contentY = pointerY + scroll.scrollY - body.top
                destination = rows.entries.count { (other, row) ->
                    other != key && contentY > row.top + row.height / 2f
                }.coerceIn(order.indices)
                rows.forEach { (other, row) ->
                    row.alpha = if (other == key) 0.4f else 1f
                    row.background = if (other == order[destination])
                        UiKit.rounded(activity, palette.primaryContainer, 12) else null
                }
            }
            val autoScroll = object : Runnable {
                override fun run() {
                    if (!inside || draggedKey == null || generation != token) return
                    val edge = UiKit.dp(activity, 48)
                    val step = UiKit.dp(activity, 8)
                    val delta = when {
                        pointerY < edge -> -step
                        pointerY > scroll.height - edge -> step
                        else -> 0
                    }
                    if (delta != 0) scroll.scrollBy(0, delta)
                    updateTarget()
                    scroll.postOnAnimation(this)
                }
            }
            stopDrag = {
                inside = false
                draggedKey = null
                scroll.removeCallbacks(autoScroll)
                rows.values.forEach { it.alpha = 1f; it.background = null }
            }
            scroll.setOnDragListener { _, event ->
                if (event.localState !== session || generation != token) return@setOnDragListener false
                when (event.action) {
                    DragEvent.ACTION_DRAG_STARTED -> draggedKey != null
                    DragEvent.ACTION_DRAG_ENTERED, DragEvent.ACTION_DRAG_LOCATION -> {
                        pointerY = event.y
                        if (!inside) {
                            inside = true
                            scroll.postOnAnimation(autoScroll)
                        }
                        updateTarget()
                        true
                    }
                    DragEvent.ACTION_DRAG_EXITED -> {
                        inside = false
                        scroll.removeCallbacks(autoScroll)
                        rows.values.forEach { it.background = null }
                        true
                    }
                    DragEvent.ACTION_DROP -> {
                        pointerY = event.y
                        updateTarget()
                        val key = draggedKey
                        if (key != null) {
                            val moved = MenuOrderPolicy.moveTo(order, key, destination)
                            if (moved != order) store.put(dragPage.key, moved.joinToString(","))
                        }
                        render(scroll.scrollY)
                        true
                    }
                    DragEvent.ACTION_DRAG_ENDED -> { stopDrag(); true }
                    else -> true
                }
            }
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
                row.addView(TextView(activity).apply {
                    text = "≡"
                    textSize = 24f
                    gravity = Gravity.CENTER
                    setTextColor(palette.onSurfaceVariant)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(UiKit.dp(activity, 48), UiKit.dp(activity, 48)))
                row.contentDescription = label
                row.isFocusable = true
                row.setOnLongClickListener {
                    draggedKey = key
                    val started = row.startDragAndDrop(ClipData.newPlainText("", ""), View.DragShadowBuilder(row), session, 0)
                    if (started) row.alpha = 0.4f else stopDrag()
                    started
                }
                // TalkBack alternatives without restoring visible reorder buttons.
                row.accessibilityDelegate = object : View.AccessibilityDelegate() {
                    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                        super.onInitializeAccessibilityNodeInfo(host, info)
                        if (index > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction(
                            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, S.MENU_ORDER_UP()))
                        if (index < order.lastIndex) info.addAction(AccessibilityNodeInfo.AccessibilityAction(
                            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, S.MENU_ORDER_DOWN()))
                    }
                    override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                        val target = when (action) {
                            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> index - 1
                            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> index + 1
                            else -> return super.performAccessibilityAction(host, action, args)
                        }
                        if (target !in order.indices) return false
                        store.put(dragPage.key, MenuOrderPolicy.moveTo(order, key, target).joinToString(","))
                        render(scroll.scrollY)
                        return true
                    }
                }
                rows[key] = row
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
        dialog.setOnDismissListener { stopDrag(); scroll.cancelDragAndDrop() }
        dialog.show()
        UiKit.applyDialogWidth(dialog, 0.92f, 520)
        UiKit.animateDialogIn(root)
    }
}

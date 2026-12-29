package com.heihun.pixivplus.ui.panel

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.heihun.pixivplus.ui.UiKit

/** Measure with the actual font scale before choosing a row or a full-width stack. */
internal class DialogActionsLayout(context: Context) : LinearLayout(context) {
    private val gap = UiKit.dp(context, 8)

    init {
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        setPadding(UiKit.dp(context, 16), UiKit.dp(context, 8),
            UiKit.dp(context, 16), UiKit.dp(context, 12))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val buttons = (0 until childCount).map { getChildAt(it) }.filter { it.visibility != View.GONE }
        val unconstrained = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        buttons.forEach {
            it.minimumHeight = UiKit.dp(context, 48)
            it.measure(unconstrained, unconstrained)
        }
        val stacked = MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED &&
            DialogActionPolicy.stacked(MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight,
                buttons.map { it.measuredWidth }, gap)
        orientation = if (stacked) VERTICAL else HORIZONTAL
        buttons.forEachIndexed { index, button ->
            val params = button.layoutParams as LayoutParams
            val width = if (stacked) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
            val start = if (!stacked && index > 0) gap else 0
            val top = if (stacked && index > 0) gap else 0
            if (params.width != width || params.height != ViewGroup.LayoutParams.WRAP_CONTENT ||
                params.weight != 0f || params.marginStart != start || params.marginEnd != 0 ||
                params.topMargin != top || params.bottomMargin != 0) {
                params.width = width
                params.height = ViewGroup.LayoutParams.WRAP_CONTENT
                params.weight = 0f
                params.marginStart = start
                params.marginEnd = 0
                params.topMargin = top
                params.bottomMargin = 0
                button.layoutParams = params
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

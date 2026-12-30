package com.heihun.pixivplus.feature.badge

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RelativeLayout
import android.widget.TextView
import java.lang.ref.WeakReference

/** Owns only the presentation changes made to one native series mark, never its visibility or data. */
internal class SeriesMarkPlacement private constructor(mark: View, private val original: ViewGroup.LayoutParams) {
    private val target = WeakReference(mark)
    private val rotation = mark.rotation
    private val label = WeakReference((mark as? ViewGroup)?.let { parent ->
        (0 until parent.childCount).map { parent.getChildAt(it) }.filterIsInstance<TextView>().singleOrNull()
    })
    private val labelRotation = label.get()?.rotation

    fun owns(mark: View?) = target.get() === mark

    fun bottomLeft() {
        val mark = target.get() ?: return
        mark.layoutParams = when (original) {
            is RelativeLayout.LayoutParams -> RelativeLayout.LayoutParams(original).apply {
                removeRule(RelativeLayout.ALIGN_PARENT_TOP)
                removeRule(RelativeLayout.ALIGN_PARENT_RIGHT)
                removeRule(RelativeLayout.ALIGN_PARENT_END)
                removeRule(RelativeLayout.CENTER_VERTICAL)
                removeRule(RelativeLayout.CENTER_IN_PARENT)
                addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
                addRule(RelativeLayout.ALIGN_PARENT_LEFT)
            }
            is FrameLayout.LayoutParams -> FrameLayout.LayoutParams(original).apply {
                gravity = Gravity.BOTTOM or Gravity.LEFT
            }
            else -> return
        }
        // The native triangle points at the top-left corner. Rotate its container to bottom-left,
        // then compensate the text so it remains upright on the opposite diagonal.
        mark.rotation = rotation - 90f
        label.get()?.let { it.rotation = (labelRotation ?: 0f) + 180f }
    }

    fun restore() {
        val mark = target.get() ?: return
        mark.layoutParams = copy(original) ?: return
        mark.rotation = rotation
        label.get()?.let { it.rotation = labelRotation ?: 0f }
    }

    companion object {
        private fun copy(params: ViewGroup.LayoutParams): ViewGroup.LayoutParams? = when (params) {
            is RelativeLayout.LayoutParams -> RelativeLayout.LayoutParams(params)
            is FrameLayout.LayoutParams -> FrameLayout.LayoutParams(params)
            else -> null
        }

        fun capture(mark: View): SeriesMarkPlacement? = mark.layoutParams?.let(::copy)?.let {
            SeriesMarkPlacement(mark, it)
        }
    }
}

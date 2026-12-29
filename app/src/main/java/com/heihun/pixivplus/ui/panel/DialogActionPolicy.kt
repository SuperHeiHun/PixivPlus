package com.heihun.pixivplus.ui.panel

/** Widths include each button's natural text, padding and minimum width. */
internal object DialogActionPolicy {
    fun stacked(available: Int, widths: List<Int>, gap: Int): Boolean =
        widths.sumOf { it.toLong() } + gap.toLong() * (widths.size - 1).coerceAtLeast(0) > available.coerceAtLeast(0)
}

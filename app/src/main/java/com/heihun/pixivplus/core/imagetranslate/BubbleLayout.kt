package com.heihun.pixivplus.core.imagetranslate

internal object BubbleLayout {
    private const val CLOSING = "。、，！？：；…)）】」』!?.,:;"
    private const val OPENING = "（(【「『"

    /** Balance vertical columns and avoid breaking before punctuation or after opening quotes. */
    fun columns(glyphs: IntArray, rows: Int): IntArray {
        require(rows > 0)
        val count = (glyphs.size + rows - 1) / rows
        var start = 0
        return IntArray(count) { column ->
            val left = glyphs.size - start
            val remaining = count - column
            val ideal = (left + remaining - 1) / remaining
            val min = maxOf(1, left - (remaining - 1) * rows)
            val max = minOf(rows, left - remaining + 1)
            val size = (min..max).minBy { n ->
                val end = start + n
                val penalty = if (end < glyphs.size && (glyphs[end].toChar() in CLOSING ||
                    glyphs[end - 1].toChar() in OPENING)) 4 else 0
                kotlin.math.abs(ideal - n) + penalty
            }
            start += size
            size
        }
    }
}

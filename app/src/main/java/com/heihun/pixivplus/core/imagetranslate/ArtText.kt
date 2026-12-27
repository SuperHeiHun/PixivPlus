package com.heihun.pixivplus.core.imagetranslate

import com.heihun.pixivplus.core.imagetranslate.VerticalText.Box

internal object ArtText {
    fun readable(text: String) = text.length in 2..16 && text.count { it in 'ぁ'..'ヿ' } >= 2 &&
        text.all { it in 'ぁ'..'ヿ' || it in "!?！？…。っ〜～" }

    private fun colorful(c: Int): Boolean {
        val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
        return maxOf(r, g, b) - minOf(r, g, b) >= 80
    }

    // Separate the fill from neutral outlines, then look for repeated glyph-sized components.
    fun enhance(pixels: IntArray) {
        for (i in pixels.indices) pixels[i] = if (colorful(pixels[i])) 0xff000000.toInt() else -1
    }

    fun candidates(src: IntArray, w: Int, h: Int, known: List<Box>): List<Box> {
        if (src.none(::colorful)) return emptyList()
        val mask = src.copyOf()
        enhance(mask)
        return VerticalText.candidates(mask, w, h).asSequence().filter { box ->
            known.none { it.duplicates(box) } && box.w * box.h <= src.size / 8 &&
                contrasted(src, mask, w, box)
        }.take(6).toList()
    }

    private fun contrasted(src: IntArray, mask: IntArray, width: Int, box: Box): Boolean {
        var ink = 0; var edges = 0; var contrast = 0
        fun edge(i: Int, j: Int) {
            if (mask[j] != -1) return
            edges++
            fun diff(shift: Int) = kotlin.math.abs((src[i] shr shift and 255) - (src[j] shr shift and 255))
            if (maxOf(diff(0), diff(8), diff(16)) >= 75) contrast++
        }
        for (y in box.t until box.b) for (x in box.l until box.r) {
            val i = y * width + x
            if (mask[i] == -1) continue
            ink++
            if (x >= box.l + 2) edge(i, i - 2)
            if (x + 2 < box.r) edge(i, i + 2)
            if (y >= box.t + 2) edge(i, i - 2 * width)
            if (y + 2 < box.b) edge(i, i + 2 * width)
        }
        return ink in box.w * box.h / 12..box.w * box.h / 2 && contrast >= 24 && contrast * 2 >= edges
    }

    fun caption(b: Box): Box = if (b.h > b.w) b.copy(l = b.r - maxOf(4, b.w / 3))
        else b.copy(t = b.b - maxOf(4, b.h / 3))
}

package com.heihun.pixivplus.core.imagetranslate

import kotlin.math.abs

/** A transparent repair patch. Mixed borders and dense illustrations fall back to a caption. */
internal object BubbleMask {
    data class Patch(val pixels: IntArray, val dark: Boolean)

    private fun channel(pixel: Int, shift: Int) = pixel ushr shift and 255
    private fun distance(a: Int, b: Int) = maxOf(abs(channel(a, 16) - channel(b, 16)),
        abs(channel(a, 8) - channel(b, 8)), abs(channel(a, 0) - channel(b, 0)))

    fun repair(src: IntArray, width: Int, height: Int): Patch? {
        require(width >= 3 && height >= 3 && src.size == width * height)
        val border = IntArray(4 * 32)
        repeat(32) { i ->
            val x = i * (width - 1) / 31
            val y = i * (height - 1) / 31
            border[i] = src[x]
            border[i + 32] = src[src.size - width + x]
            border[i + 64] = src[y * width]
            border[i + 96] = src[y * width + width - 1]
        }
        fun median(shift: Int) = border.map { channel(it, shift) }.sorted()[64]
        val bg = (255 shl 24) or (median(16) shl 16) or (median(8) shl 8) or median(0)
        if (border.count { distance(it, bg) > 38 || it ushr 24 < 240 } > 15) return null
        val dark = median(16) * 3 + median(8) * 6 + median(0) < 1280
        val patch = IntArray(src.size)
        var ink = 0
        for (y in 1 until height - 1) for (x in 1 until width - 1) {
            val i = y * width + x
            if (distance(src[i], bg) < 58) continue
            ink++
            // Interpolate nearby background, dilating the text mask by one antialiased pixel.
            var red = 0; var green = 0; var blue = 0; var count = 0
            for (d in 1..8) {
                fun add(p: Int) {
                    val c = src[p]
                    if (distance(c, bg) < 30) {
                        red += channel(c, 16); green += channel(c, 8); blue += channel(c, 0); count++
                    }
                }
                if (x >= d) add(i - d)
                if (x + d < width) add(i + d)
                if (y >= d) add(i - width * d)
                if (y + d < height) add(i + width * d)
                if (count >= 3) break
            }
            val fill = if (count == 0) bg else (255 shl 24) or ((red / count) shl 16) or
                ((green / count) shl 8) or (blue / count)
            for (row in -1..1) for (col in -1..1) patch[i + width * row + col] = fill
        }
        return if (ink < 3 || ink > src.size * 0.42) null else Patch(patch, dark)
    }
}

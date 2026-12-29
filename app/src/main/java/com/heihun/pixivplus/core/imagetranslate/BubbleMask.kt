package com.heihun.pixivplus.core.imagetranslate

import kotlin.math.abs

/** A transparent repair patch. Mixed borders and dense illustrations fall back to a caption. */
internal object BubbleMask {
    data class Area(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = right - left
        val height get() = bottom - top
    }
    data class Patch(val pixels: IntArray, val dark: Boolean, val area: Area? = null)

    /** Largest clear rectangle containing the crop centre. Never move text into a distant corner. */
    fun textArea(protected: BooleanArray, width: Int, height: Int): Area? {
        require(width > 0 && height > 0 && protected.size == width * height)
        val heights = IntArray(width)
        val stack = IntArray(width + 1)
        var best: Area? = null
        var largest = 0
        for (y in 0 until height) {
            for (x in 0 until width) heights[x] = if (protected[y * width + x]) 0 else heights[x] + 1
            var count = 0
            for (x in 0..width) {
                val current = if (x == width) 0 else heights[x]
                while (count > 0 && heights[stack[count - 1]] > current) {
                    val h = heights[stack[--count]]
                    val left = if (count == 0) 0 else stack[count - 1] + 1
                    val top = y + 1 - h
                    val area = (x - left) * h
                    if (area > largest && width / 2 in left until x && height / 2 in top..y) {
                        best = Area(left, top, x, y + 1)
                        largest = area
                    }
                }
                if (x < width) stack[count++] = x
            }
        }
        return best
    }

    private fun channel(pixel: Int, shift: Int) = pixel ushr shift and 255
    private fun distance(a: Int, b: Int) = maxOf(abs(channel(a, 16) - channel(b, 16)),
        abs(channel(a, 8) - channel(b, 8)), abs(channel(a, 0) - channel(b, 0)))

    private fun dark(pixel: Int) = channel(pixel, 16) * 3 + channel(pixel, 8) * 6 + channel(pixel, 0) < 1280

    /** Use a neutral caption only when there is no dominant local background. */
    fun caption(src: IntArray): Pair<Int, Boolean> {
        val bins = IntArray(4096)
        fun bin(c: Int) = (channel(c, 16) shr 4 shl 8) or (channel(c, 8) shr 4 shl 4) or (channel(c, 0) shr 4)
        for (c in src) bins[bin(c)]++
        val peak = bins.indices.maxBy { bins[it] }
        val sample = src.first { bin(it) == peak }
        var r = 0; var g = 0; var b = 0; var n = 0
        for (c in src) if (distance(c, sample) < 35) {
            r += channel(c, 16); g += channel(c, 8); b += channel(c, 0); n++
        }
        val color = if (n * 3 < src.size) 0xfffafafa.toInt()
            else (255 shl 24) or (r / n shl 16) or (g / n shl 8) or (b / n)
        return color to dark(color)
    }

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
        if (border.count { distance(it, bg) > 44 || it ushr 24 < 240 } > 32) return null
        val dark = dark(bg)
        val patch = IntArray(src.size)
        var ink = 0
        // Preserve bubble outlines and illustration contours entering through the crop edge.
        val protected = BooleanArray(src.size)
        val queue = IntArray(src.size)
        var tail = 0; var head = 0
        fun mark(i: Int) {
            if (!protected[i] && distance(src[i], bg) >= 48) { protected[i] = true; queue[tail++] = i }
        }
        for (x in 0 until width) { mark(x); mark(src.size - width + x) }
        for (y in 0 until height) { mark(y * width); mark((y + 1) * width - 1) }
        while (head < tail) {
            val i = queue[head++]
            if (i % width > 0) mark(i - 1)
            if (i % width < width - 1) mark(i + 1)
            if (i >= width) mark(i - width)
            if (i < src.size - width) mark(i + width)
        }
        if (tail > src.size / 6) return null
        val radius = if (minOf(width, height) >= 64) 2 else 1
        for (y in 1 until height - 1) for (x in 1 until width - 1) {
            val i = y * width + x
            if (protected[i] || distance(src[i], bg) < 48) continue
            ink++
            // Interpolate nearby background and cover antialiased stroke edges.
            var red = 0; var green = 0; var blue = 0; var count = 0
            for (d in 1..16) {
                fun add(p: Int) {
                    val c = src[p]
                    if (distance(c, bg) < 36 && abs(distance(c, bg) - distance(c, src[i])) > 12) {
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
            for (row in maxOf(0, y - radius)..minOf(height - 1, y + radius))
                for (col in maxOf(0, x - radius)..minOf(width - 1, x + radius)) {
                    val p = row * width + col
                    if (!protected[p]) patch[p] = fill
                }
        }
        if (ink < 3 || ink > src.size * 0.42) return null
        // An empty area makes the renderer skip this overlay instead of painting a caption over contours.
        val area = textArea(protected, width, height) ?: Area(0, 0, 0, 0)
        return Patch(patch, dark, area)
    }
}

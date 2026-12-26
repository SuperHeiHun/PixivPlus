package com.heihun.pixivplus.core.imagetranslate

/** Find columns of similarly sized dark glyphs, including text outside closed bubbles. */
internal object VerticalText {
    data class Box(val l: Int, val t: Int, val r: Int, val b: Int) {
        val w get() = r - l
        val h get() = b - t
        fun duplicates(other: Box): Boolean {
            val dx = (minOf(r, other.r) - maxOf(l, other.l)).coerceAtLeast(0)
            val dy = (minOf(b, other.b) - maxOf(t, other.t)).coerceAtLeast(0)
            return dx * dy >= minOf(w * h, other.w * other.h) * 0.55
        }
    }

    fun candidates(pixels: IntArray, width: Int, height: Int): List<Box> {
        val glyphs = glyphs(pixels, width, height)
        fun Box.transpose() = Box(t, l, b, r)
        val vertical = lines(glyphs, width, height, 2)
        val horizontal = lines(glyphs.map { it.transpose() }.sortedBy { it.t }, height, width, 2).map { it.transpose() }
        val result = mutableListOf<Box>()
        for (box in (vertical + horizontal).sortedByDescending { maxOf(it.w, it.h) }) {
            if (box.w * box.h > width * height / 3 || result.any { it.duplicates(box) }) continue
            result.add(box)
            if (result.size == 40) break
        }
        return result
    }

    fun columns(pixels: IntArray, width: Int, height: Int) = lines(glyphs(pixels, width, height), width, height, 3)

    private fun glyphs(pixels: IntArray, width: Int, height: Int): List<Box> {
        val ink = BooleanArray(pixels.size) { (pixels[it] ushr 8 and 255) < 145 }
        val queue = IntArray(pixels.size)
        val glyphs = mutableListOf<Box>()
        for (start in ink.indices) {
            if (!ink[start]) continue
            var head = 0
            var tail = 0
            fun add(i: Int) {
                if (ink[i]) { ink[i] = false; queue[tail++] = i }
            }
            add(start)
            var l = width; var r = 0; var t = height; var b = 0
            while (head < tail) {
                val i = queue[head++]
                val x = i % width; val y = i / width
                l = minOf(l, x); r = maxOf(r, x + 1)
                t = minOf(t, y); b = maxOf(b, y + 1)
                if (x > 0) add(i - 1)
                if (x + 1 < width) add(i + 1)
                if (y > 0) add(i - width)
                if (y + 1 < height) add(i + width)
            }
            val w = r - l; val h = b - t
            if (h in 7..96 && w in 5..96 && w * 2 >= h && w <= h * 2 &&
                tail in (w * h / 8)..(w * h * 4 / 5)) glyphs.add(Box(l, t, r, b))
        }
        return glyphs
    }

    private fun lines(glyphs: List<Box>, width: Int, height: Int, minimum: Int): List<Box> {
        val columns = mutableListOf<Box>()
        val used = BooleanArray(glyphs.size)
        for ((index, first) in glyphs.withIndex()) {
            if (used[index]) continue
            val size = maxOf(first.w, first.h)
            var bottom = first.b
            val hits = mutableListOf(index)
            for (i in index + 1 until glyphs.size) {
                val g = glyphs[i]
                if (g.t > bottom + size * 2) break
                if (used[i] || g.t < bottom - size / 4 || g.h !in size / 2..size * 2 ||
                    kotlin.math.abs(g.l + g.r - first.l - first.r) > size * 2 / 3) continue
                hits.add(i)
                bottom = g.b
            }
            if (hits.size < minimum) continue
            hits.forEach { used[it] = true }
            val pad = size / 4
            columns.add(Box((hits.minOf { glyphs[it].l } - pad).coerceAtLeast(0),
                (first.t - pad).coerceAtLeast(0), (hits.maxOf { glyphs[it].r } + pad).coerceAtMost(width),
                (bottom + pad).coerceAtMost(height)))
        }
        return columns.sortedByDescending { it.h.toFloat() / it.w }
    }
}

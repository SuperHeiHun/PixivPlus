package com.heihun.pixivplus.core.imagetranslate

import com.heihun.pixivplus.core.imagetranslate.VerticalText.Box
import kotlin.math.abs

/** Axis-aligned text lines; use the actual gap between neighbors, not the whole group's width. */
internal object BubbleLines {
    data class Group(val bounds: Box, val indices: List<Int>, val vertical: Boolean)

    private fun Box.union(b: Box) = Box(minOf(l, b.l), minOf(t, b.t), maxOf(r, b.r), maxOf(this.b, b.b))
    private fun Box.cross(vertical: Boolean) = if (vertical) this else Box(t, l, b, r)

    private fun adjacent(first: Box, other: Box, vertical: Boolean, pixel: (Int, Int) -> Int): Boolean {
        val a = first.cross(vertical); val b = other.cross(vertical)
        val size = minOf(a.w, b.w)
        if (maxOf(a.w, b.w) > size * 2) return false
        val from = minOf(a.r, b.r); val until = maxOf(a.l, b.l)
        val gap = until - from
        if (gap !in -(size / 5)..size) return false
        val start = maxOf(a.t, b.t); val overlap = minOf(a.b, b.b) - start
        if (overlap < minOf(a.h, b.h) * .48 || overlap < size / 2) return false
        if (gap <= 0) return true
        // A contour crosses most of the gap probes; isolated ink and antialiasing do not.
        var clear = 0
        val centers = IntArray(7)
        for (j in 0..6) {
            val y = start + (2 * j + 1) * overlap / 14
            var low = 255; var high = 0
            for (x in from until until) {
                val c = if (vertical) pixel(x, y) else pixel(y, x)
                val light = ((c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255)) / 10
                low = minOf(low, light); high = maxOf(high, light)
                if (x == from + gap / 2) centers[j] = light
            }
            if (high - low < 56) clear++
        }
        centers.sort()
        return clear >= 5 && centers.count { abs(it - centers[3]) < 40 } >= 5
    }

    fun group(boxes: List<Box>, width: Int, height: Int, pixel: (Int, Int) -> Int): List<Group> {
        val pending = boxes.indices.sortedBy { boxes[it].t }.toMutableList()
        val result = mutableListOf<Group>()
        while (pending.isNotEmpty()) {
            val parts = mutableListOf(pending.removeAt(0))
            var bounds = boxes[parts.first()]
            val vertical = bounds.h > bounds.w
            fun blocked(box: Box) = minOf(box.r, bounds.r) > maxOf(box.l, bounds.l) &&
                minOf(box.b, bounds.b) > maxOf(box.t, bounds.t)
            while (pending.isNotEmpty()) {
                val next = pending.filter { i ->
                    val b = boxes[i]
                    (b.h > b.w) == vertical && parts.any { adjacent(boxes[it], b, vertical, pixel) }
                }.minByOrNull { i -> bounds.union(boxes[i]).let { it.w * it.h } } ?: break
                val old = bounds
                bounds = bounds.union(boxes[next])
                if (bounds.w * bounds.h > width * height / 3 || result.any { blocked(it.bounds) } ||
                    pending.any { it != next && blocked(boxes[it]) && !blockedByPadding(boxes[it], bounds, vertical) }) {
                    bounds = old
                    break
                }
                parts.add(next); pending.remove(next)
            }
            if (vertical) parts.sortByDescending { boxes[it].r } else parts.sortBy { boxes[it].t }
            result.add(Group(bounds, parts, vertical))
        }
        return buildList {
            while (result.isNotEmpty()) {
                val top = result.minBy { it.bounds.t }.bounds
                val row = result.filter { it.bounds.t <= (top.t + top.b) / 2 }.sortedByDescending { it.bounds.r }
                addAll(row); result.removeAll(row.toSet())
            }
        }
    }

    private fun blockedByPadding(box: Box, bounds: Box, vertical: Boolean): Boolean {
        val a = box.cross(vertical); val b = bounds.cross(vertical)
        return minOf(a.r, b.r) - maxOf(a.l, b.l) <= a.w / 5
    }
}

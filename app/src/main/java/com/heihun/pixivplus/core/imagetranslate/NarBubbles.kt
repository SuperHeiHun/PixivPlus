package com.heihun.pixivplus.core.imagetranslate

import com.heihun.pixivplus.core.imagetranslate.VerticalText.Box
import com.heihun.pixivplus.core.task.TaskExecution
import kotlin.math.abs
import kotlin.math.roundToInt

/** Group before recognition so the model sees a complete utterance, including short columns. */
internal object NarBubbles {
    private val Box.area get() = w * h
    private fun Box.cover(other: Box) = Box(minOf(l, other.l), minOf(t, other.t), maxOf(r, other.r), maxOf(b, other.b))

    // Follow a vertical ellipsis only across clean whitespace. Stop at panel lines or other ink.
    internal fun extend(box: Box, width: Int, height: Int, scale: Double, light: (Int, Int) -> Int): Box {
        if (box.w !in 1..(32 * scale).roundToInt() || box.h > 130 * scale || box.w > box.h * 1.6) return box
        val pad = (2 * scale).roundToInt().coerceAtLeast(1)
        fun scan(direction: Int): Int {
            val start = if (direction > 0) box.b else box.t - 1
            var first = -1; var center = 0; var last = -1; var period = 0
            var count = 0; var depth = 0; var accepted = 0
            for (offset in 0..(52 * scale).roundToInt()) {
                val y = start + direction * offset
                if (y !in 0 until height || offset - last > 10 * scale) break
                var left = box.r; var right = box.l - 1
                for (x in box.l until box.r) if (light(x, y) < 160) {
                    left = minOf(left, x); right = x
                }
                if (left > right) { depth = 0; continue }
                if (right - left + 1 > 4.5 * scale || left == box.l || right == box.r - 1) break
                val x = (left + right) / 2
                if (count > 0 && abs(x - center) > 1.5 * scale) break
                if (depth == 0) {
                    val spacing = offset - first
                    if (count > 0 && (spacing < 3 * scale || spacing > 8.5 * scale)) break
                    if (count > 1 && abs(spacing - period) > 1.5 * scale) break
                    if (count == 0) center = x
                    if (count == 1) period = spacing
                    first = offset; count++
                }
                if (++depth > 4.5 * scale) break
                if (count == 3 || count == 6) accepted = offset + 1
                last = offset
            }
            return accepted
        }
        val top = scan(-1); val bottom = scan(1)
        if (top + bottom == 0) return box
        return Box(maxOf(0, box.l - pad), maxOf(0, box.t - top - pad),
            minOf(width, box.r + pad), minOf(height, box.b + bottom + pad))
    }

    // Read the short right-hand column separately before joining it to the longer utterance.
    fun lead(body: Box, right: Box, text: String, light: (Int, Int) -> Int): Boolean {
        val w = right.w
        val gap = right.l - body.r
        val offset = body.t - right.t
        val top = maxOf(body.t, right.t); val bottom = minOf(body.b, right.b)
        if (gap !in 1..w || body.w <= 1.5 * w || body.h <= body.w || right.h <= 1.5 * w ||
            right.h > 3.3 * w || right.h >= .65 * body.h || offset < -.2 * w || offset >= 2 * w ||
            bottom <= top || text.count(Char::isLetterOrDigit) !in 1..3) return false
        var sum = 0L
        for (x in body.r until right.l) {
            var ink = 0
            for (y in top until bottom) {
                val v = light(x, y); sum += v
                if (v < 155) ink++
            }
            if (ink >= .3 * (bottom - top)) return false
        }
        return sum > 235L * gap * (bottom - top)
    }

    fun group(pixels: IntArray, width: Int, height: Int, lines: List<Box>): List<Box> {
        require(width * height == pixels.size && minOf(width, height) > 0)
        val gray = ByteArray(pixels.size) { i ->
            val c = pixels[i]
            (((c ushr 16 and 255) * 3 + (c ushr 8 and 255) * 6 + (c and 255)) / 10).toByte()
        }
        fun light(x: Int, y: Int) = gray[y * width + x].toInt() and 255
        val scale = maxOf(width, height) / 960.0
        fun adjacent(a: Box, b: Box): Boolean {
            val m = minOf(a.w, b.w); val n = minOf(a.h, b.h)
            val x = maxOf(a.l, b.l); val y = maxOf(a.t, b.t)
            val dx = x - minOf(a.r, b.r); val dy = y - minOf(a.b, b.b)
            val top = abs(a.t - b.t)
            if (a.w > 1.45 * a.h && b.w > 1.45 * b.h)
                return dx < .9 * n && dy < -.6 * n && maxOf(a.h, b.h) < 2 * n
            if (a.w > 1.25 * a.h || b.w > 1.25 * b.h) return false
            if (dx < -.3 * m && dy >= 0 && dy <= 1.15 * m && maxOf(a.w, b.w) < 1.9 * m) {
                if (dy > .6 * m && maxOf(a.w, b.w) < 1.5 * m && abs(a.l - b.l) > .3 * m &&
                    abs(a.l - b.l) < .7 * m && n > 1.5 * m) return false
                if (n > 2 * m && (dx >= -.55 * m || dy > .75 * m)) return false
                for (row in y - dy until y) {
                    var ink = 0
                    for (col in x until x - dx) if (light(col, row) < 155) ink++
                    if (ink >= -.7 * dx) return false
                }
                return true
            }
            if (dx < -.36 * m || dx > .9 * m || dy >= 0 || maxOf(a.w, b.w) > 3.3 * m) return false
            var sum = 0L
            for (col in x - dx until x) {
                var ink = 0
                for (row in y until y - dy) {
                    val v = light(col, row); sum += v
                    if (v < 165) ink++
                }
                if (ink > -.6 * dy) return false
            }
            if (dx > 0 && sum > 235L * dx * -dy && maxOf(a.w, b.w) < 2 * m &&
                (top < 6 * scale || top <= .8 * m && n < 2.1 * m)) return true
            if (dx > .69 * m || top > maxOf(8 * scale, .27 * m) && dx > 0 && n < 4.5 * m) return false
            return dy < -.4 * n && top <= maxOf(9 * scale, 2.5 * m)
        }
        val groups = lines.map { mutableListOf(it) }.toMutableList()
        for (a in lines.indices) for (b in a + 1 until lines.size) {
            if (!adjacent(lines[a], lines[b])) continue
            val first = groups.first { lines[a] in it }; val second = groups.first { lines[b] in it }
            if (first === second) continue
            if ((first + second).reduce { u, v -> u.cover(v) }.area > pixels.size / 3) continue
            first.addAll(second); groups.remove(second)
        }
        val boxes = groups.map { it.reduce { a, b -> a.cover(b) } }.toMutableList()
        val visited = BooleanArray(gray.size) { (gray[it].toInt() and 255) <= 160 }
        val queue = IntArray(gray.size)
        for (start in visited.indices) {
            if (start % 65536 == 0) TaskExecution.check()
            if (visited[start]) continue
            var head = 0; var tail = 0
            fun add(i: Int) {
                if (!visited[i]) { visited[i] = true; queue[tail++] = i }
            }
            add(start)
            var l = width; var r = 0; var t = height; var b = 0
            while (head < tail) {
                val i = queue[head++]; val x = i % width; val y = i / width
                l = minOf(l, x); r = maxOf(r, x + 1); t = minOf(t, y); b = maxOf(b, y + 1)
                if (x > 0) add(i - 1)
                if (x + 1 < width) add(i + 1)
                if (y > 0) add(i - width)
                if (y + 1 < height) add(i + width)
            }
            val w = r - l; val h = b - t
            if (w / scale !in 22.0..170.0 || h / scale !in 32.0..235.0 || tail <= .52 * w * h) continue
            // Flood the exterior of this white component; only enclosed dark strokes count.
            val blocked = BooleanArray(w * h)
            for (j in 0 until tail) {
                val i = queue[j]; blocked[(i / width - t) * w + i % width - l] = true
            }
            val white = tail; head = 0; tail = 0
            fun outside(i: Int) {
                if (!blocked[i]) { blocked[i] = true; queue[tail++] = i }
            }
            for (x in 0 until w) { outside(x); outside(w * (h - 1) + x) }
            for (y in 0 until h) { outside(y * w); outside(y * w + w - 1) }
            while (head < tail) {
                val i = queue[head++]
                if (i % w > 0) outside(i - 1)
                if (i % w + 1 < w) outside(i + 1)
                if (i >= w) outside(i - w)
                if (i + w < blocked.size) outside(i + w)
            }
            var count = 0; var gap = 0; var cut = 0; var last = -1
            var left = w; var right = 0; var top = h; var bottom = 0
            for (y in 0 until h) for (x in 0 until w) {
                if (blocked[y * w + x] || light(l + x, t + y) > 160) continue
                if (last >= 0 && y - last > gap) { gap = y - last; cut = count }
                last = y; queue[count++] = y * w + x
                left = minOf(left, x); right = maxOf(right, x + 1); top = minOf(top, y); bottom = y + 1
            }
            val iw = right - left; val ih = bottom - top
            if (count < 24 * scale * scale || count > .18 * white || minOf(left, top, w - right, h - bottom) < 3 * scale ||
                ih < 14 * scale || iw < 7 * scale || iw > .76 * w || abs(left + right - w) > .4 * w || abs(top + bottom - h) > .42 * h) continue
            val pad = (2 * scale).roundToInt().coerceAtLeast(1)
            fun bounds(from: Int, end: Int): Box {
                var lo = w; var hi = 0
                for (j in from until end) { lo = minOf(lo, queue[j] % w); hi = maxOf(hi, queue[j] % w + 1) }
                return Box(l + lo - pad, t + queue[from] / w - pad, l + hi + pad, t + queue[end - 1] / w + 1 + pad)
            }
            val box = bounds(0, count)
            val hits = boxes.filter { it.duplicates(box) }
            if (hits.isEmpty() && !(h > w && ih > 1.8 * iw && ih > .5 * h && white > .59 * w * h)) continue
            if (hits.any { it.area > box.area * 1.8 }) continue
            if (gap > 10 * scale && ih > 60 * scale && iw > 40 * scale && minOf(cut, count - cut) > 35 * scale * scale) {
                val upper = bounds(0, cut); val lower = bounds(cut, count)
                if (upper.l - lower.r > 8 * scale) {
                    boxes.removeAll(hits.toSet()); boxes.add(upper); boxes.add(lower); continue
                }
            }
            if (hits.isEmpty() || hits.size == 1 && hits[0].area < .46 * box.area && h < 4 * w && hits[0].h < .83 * box.h ||
                hits.size >= 2 && iw < .58 * w && ih > .58 * h && white > .72 * w * h && hits.all { it.cover(box).area <= box.area * 1.2 }) {
                boxes.removeAll(hits.toSet()); boxes.add(box)
            }
            if (boxes.size >= 80) break
        }
        return buildList<Box> {
            for (original in boxes) {
                val expanded = extend(original, width, height, scale, ::light)
                val box = if (expanded == original || boxes.any { other -> other !== original &&
                    other.l < expanded.r && expanded.l < other.r && other.t < expanded.b && expanded.t < other.b
                }) original else expanded
                if (minOf(box.w, box.h) >= 6 && none { it.duplicates(box) }) add(box)
                if (size == 40) break
            }
        }
    }
}

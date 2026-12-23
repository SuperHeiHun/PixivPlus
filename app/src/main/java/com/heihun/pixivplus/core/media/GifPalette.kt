package com.heihun.pixivplus.core.media

/** Per-frame adaptive palette. Exact colours for artwork with at most 256 colours. */
internal object GifPalette {
    data class Indexed(val colors: IntArray, val pixels: IntArray)

    fun index(rgb: IntArray): Indexed {
        val exact = LinkedHashMap<Int, Int>()
        for (color in rgb) {
            exact.getOrPut(color and 0xffffff) { exact.size }
            if (exact.size > 256) break
        }
        if (exact.size <= 256) return Indexed(exact.keys.toIntArray().copyOf(256),
            IntArray(rgb.size) { exact.getValue(rgb[it] and 0xffffff) })

        val count = IntArray(32768)
        val red = LongArray(32768)
        val green = LongArray(32768)
        val blue = LongArray(32768)
        fun bin(c: Int) = (c ushr 9 and 0x7c00) or (c ushr 6 and 0x3e0) or (c ushr 3 and 31)
        for (c in rgb) {
            val b = bin(c)
            count[b]++
            red[b] += c ushr 16 and 255
            green[b] += c ushr 8 and 255
            blue[b] += c and 255
        }
        val boxes = mutableListOf(count.indices.filter { count[it] > 0 })
        fun channel(b: Int, shift: Int) = b ushr shift and 31
        fun range(box: List<Int>, shift: Int) = box.maxOf { channel(it, shift) } - box.minOf { channel(it, shift) }
        while (boxes.size < 256) {
            com.heihun.pixivplus.core.task.TaskExecution.check()
            val selected = boxes.indices.filter { boxes[it].size > 1 }.maxByOrNull { i ->
                boxes[i].sumOf { count[it].toLong() } * listOf(10, 5, 0).maxOf { range(boxes[i], it) }
            } ?: break
            val box = boxes.removeAt(selected)
            val shift = listOf(10, 5, 0).maxBy { range(box, it) }
            val sorted = box.sortedBy { channel(it, shift) }
            val half = sorted.sumOf { count[it].toLong() } / 2
            var weight = 0L
            var split = 0
            while (split < sorted.lastIndex && weight < half) weight += count[sorted[split++]]
            split = split.coerceIn(1, sorted.lastIndex)
            boxes.add(sorted.take(split))
            boxes.add(sorted.drop(split))
        }
        val colors = IntArray(256)
        val lookup = IntArray(32768)
        boxes.forEachIndexed { i, box ->
            val weight = box.sumOf { count[it].toLong() }
            colors[i] = ((box.sumOf { red[it] } / weight).toInt() shl 16) or
                ((box.sumOf { green[it] } / weight).toInt() shl 8) or (box.sumOf { blue[it] } / weight).toInt()
            box.forEach { lookup[it] = i }
        }
        return Indexed(colors, IntArray(rgb.size) { lookup[bin(rgb[it])] })
    }
}

package com.heihun.pixivplus.core.imagetranslate

import ai.onnxruntime.OnnxTensor
import android.graphics.Bitmap
import android.graphics.Rect
import com.heihun.pixivplus.core.task.TaskExecution
import org.json.JSONObject
import java.io.File
import java.nio.FloatBuffer
import java.nio.IntBuffer
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Single-crop CPU inference for muscgab/manga-ocr-nar-small-distil. */
internal object NarOcr {
    data class Grid(val rows: Int, val cols: Int, val width: Int, val height: Int)
    private val grids = object : LinkedHashMap<Pair<Int, Int>, Grid>(32, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Int, Int>, Grid>?) = size > 256
    }
    private val positions = object : LinkedHashMap<Pair<Int, Int>, Pair<IntArray, IntArray>>(32, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Int, Int>, Pair<IntArray, IntArray>>?) = size > 64
    }

    fun padding(w: Int, h: Int, pageEdge: Int): Int {
        val short = minOf(w, h)
        val fraction = when {
            maxOf(w, h) >= 6 * short -> .15
            w * 960 >= 90 * pageEdge && h >= 2 * w -> .20
            else -> .10
        }
        return (short * fraction).roundToInt()
    }

    private val repeatedKana = Regex("([ぁ-んァ-ン])\\1")
    fun refine(text: String, alternate: () -> String?): String {
        val repeats = repeatedKana.findAll(text).count()
        if (repeats < 2) return text
        val alt = alternate() ?: return text
        return if (alt.length >= 5 && kotlin.math.abs(alt.length - text.length) <= 1 &&
            repeatedKana.findAll(alt).count() < repeats && readable(alt, true)) alt else text
    }

    // A wider crop can restore a radical, but only accept it when a separate column agrees.
    internal fun confirmColumn(text: String, box: VerticalText.Box, edge: Int,
                               read: (VerticalText.Box, Int) -> String): String {
        if (box.w * 960 !in 32 * edge..50 * edge || box.h <= 1.7 * box.w || box.h >= 3.4 * box.w ||
            text.count(Char::isLetterOrDigit) < 9 || text.none { it in '一'..'鿿' }) return text
        val alt = read(box, (box.w * .2).roundToInt())
        if (alt.length != text.length) return text
        val index = text.indices.singleOrNull { text[it] != alt[it] } ?: return text
        if (index !in text.length / 3..text.length - 4 || text[index] !in '一'..'鿿' || alt[index] !in '一'..'鿿') return text
        val left = box.copy(r = box.l + (box.w * .4).roundToInt())
        return if (read(left, (left.w * .1).roundToInt()) == alt.substring(index)) alt else text
    }

    private fun binary(source: Bitmap, crop: Rect): Bitmap? {
        val w = crop.width(); val h = crop.height()
        if (w * h > 512 * 1024) return null
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, crop.left, crop.top, w, h)
        var white = 0
        for (i in pixels.indices) {
            val c = pixels[i]
            val gray = ((c ushr 16 and 255) * 3 + (c ushr 8 and 255) * 6 + (c and 255)) / 10
            if (gray > 225) white++
            pixels[i] = if (gray > 100) -1 else 0xff000000.toInt()
        }
        if (white * 2 <= pixels.size) return null
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    @Synchronized fun grid(w: Int, h: Int): Grid {
        require(w > 0 && h > 0)
        grids[w to h]?.let { return it }
        val scale = (1..324).maxOf { cols -> minOf(cols * 14.0 / w, (324 / cols) * 14.0 / h) }
        val width = (w * scale).roundToInt().coerceAtLeast(1)
        val height = (h * scale).roundToInt().coerceAtLeast(1)
        return Grid(ceil(height / 14.0).toInt(), ceil(width / 14.0).toInt(), width, height).also { grids[w to h] = it }
    }

    @Synchronized private fun positions(g: Grid) = positions.getOrPut(g.rows to g.cols) {
        val count = g.rows * g.cols
        IntArray(count) { it / g.cols } to IntArray(count) { it % g.cols }
    }

    fun decode(ids: LongArray, chars: List<String>): String = buildString {
        for (id in ids) {
            if (id == chars.size.toLong()) break
            require(id in 0L until chars.size.toLong())
            append(chars[id.toInt()])
        }
    }.trim()

    private fun features(src: Bitmap, box: Rect, g: Grid, effect: Boolean): FloatArray {
        val crop = Bitmap.createBitmap(src, box.left, box.top, box.width(), box.height())
        val image = Bitmap.createScaledBitmap(crop, g.width, g.height, true)
        val pixels = IntArray(g.width * g.height)
        try { image.getPixels(pixels, 0, g.width, 0, 0, g.width, g.height) }
        finally {
            if (image !== crop) image.recycle()
            if (crop !== src) crop.recycle()
        }
        if (effect) ArtText.enhance(pixels)
        val mean = floatArrayOf(0.48145466f, 0.4578275f, 0.40821073f)
        val std = floatArrayOf(0.26862954f, 0.26130258f, 0.27577711f)
        val data = FloatArray(g.rows * g.cols * 588)
        for (channel in 0..2) {
            fun value(i: Int) = (pixels[i] ushr (16 - channel * 8)) and 255
            val border = IntArray(2 * (g.width + g.height))
            var p = 0
            for (x in 0 until g.width) { border[p++] = value(x); border[p++] = value(pixels.size - g.width + x) }
            for (y in 0 until g.height) { border[p++] = value(y * g.width); border[p++] = value((y + 1) * g.width - 1) }
            border.sort()
            val median = (border[p / 2 - 1] + border[p / 2]) / 2
            for (y in 0 until g.rows * 14) for (x in 0 until g.cols * 14) {
                val raw = if (x < g.width && y < g.height) value(y * g.width + x) else median
                val patch = y / 14 * g.cols + x / 14
                data[patch * 588 + channel * 196 + y % 14 * 14 + x % 14] = (raw / 255f - mean[channel]) / std[channel]
            }
        }
        return data
    }

    fun readable(text: String, detected: Boolean): Boolean {
        val count = text.count { it in 'ぁ'..'ヿ' || it in '一'..'鿿' }
        return count >= 2 || (detected && count == 1 && text.length <= 4 &&
            text.all { it in 'ぁ'..'ヿ' || it in '一'..'鿿' || it in "!?！？…。" })
    }

    fun retry(root: File, source: Bitmap, candidates: List<Rect>, detected: List<VerticalText.Box> = emptyList(),
              art: List<VerticalText.Box> = emptyList(), artStart: Int = 0, grouped: Boolean = false,
              directDetector: Boolean = false): List<Region> {
        if (candidates.isEmpty()) return emptyList()
        val vocab = JSONObject(NarModels.vocab.file(root).readText()).getJSONArray("characters")
        require(vocab.length() == 6817)
        val chars = List(vocab.length()) { vocab.getString(it) }
        return OnnxSessions.use(root, NarModels.graph.file(root), { NarModels.verify(root) },
            listOf(NarModels.graph.file(root), NarModels.vocab.file(root))) { env, session ->
                candidates.mapIndexedNotNull { index, box ->
                    TaskExecution.check()
                    val bounds = VerticalText.Box(box.left, box.top, box.right, box.bottom)
                    val effect = index >= artStart && bounds in art
                    val crop = if (!grouped) box else Rect(box).apply {
                        val pad = if (effect || directDetector) (minOf(width(), height()) * .1).roundToInt()
                            else padding(width(), height(), maxOf(source.width, source.height))
                        inset(-pad, -pad)
                        if (!intersect(0, 0, source.width, source.height)) return@mapIndexedNotNull null
                    }
                    val tensors = mutableMapOf<String, OnnxTensor>()
                    fun input(name: String, values: IntArray) {
                        tensors[name] = OnnxTensor.createTensor(env, IntBuffer.wrap(values), longArrayOf(values.size.toLong()))
                    }
                    fun infer(bitmap: Bitmap, rect: Rect): String = try {
                        val g = grid(rect.width(), rect.height())
                        val count = g.rows * g.cols
                        tensors["P"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(features(bitmap, rect, g, effect)), longArrayOf(count.toLong(), 588))
                        val (rows, cols) = positions(g)
                        input("R", rows)
                        input("C", cols)
                        input("H", intArrayOf(g.rows))
                        input("W", intArrayOf(g.cols))
                        session.run(tensors).use { result ->
                            val output = result[0] as OnnxTensor
                            val ids = output.longBuffer?.let { b -> LongArray(b.remaining()).also { b.get(it) } }
                                ?: output.intBuffer.let { b -> LongArray(b.remaining()) { b.get().toLong() } }
                            require(ids.size == 65)
                            decode(ids, chars)
                        }
                    } finally { tensors.values.forEach { it.close() }; tensors.clear() }
                    val first = infer(source, crop)
                    val refined = if (!grouped || effect || directDetector) first else refine(first) {
                        TaskExecution.check()
                        val mask = binary(source, crop) ?: return@refine null
                        try { infer(mask, Rect(0, 0, mask.width, mask.height)) } finally { mask.recycle() }
                    }
                    val text = if (!grouped || effect || directDetector || refined != first) refined else
                        confirmColumn(first, bounds, maxOf(source.width, source.height)) { part, pad ->
                            TaskExecution.check()
                            val rect = Rect(part.l - pad, part.t - pad, part.r + pad, part.b + pad)
                            if (!rect.intersect(0, 0, source.width, source.height) ||
                                candidates.any { it !== box && Rect.intersects(it, rect) }) first else infer(source, rect)
                        }
                    val valid = if (effect) ArtText.readable(text) else readable(text, bounds in detected)
                    val vertical = if (grouped) bounds.h * 1.45 > bounds.w else null
                    if (valid) Region(box, text, 65f, vertical, effect) else null
                }
        }
    }
}

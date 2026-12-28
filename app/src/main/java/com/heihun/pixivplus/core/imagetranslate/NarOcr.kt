package com.heihun.pixivplus.core.imagetranslate

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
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

    fun grid(w: Int, h: Int): Grid {
        require(w > 0 && h > 0)
        val scale = (1..324).maxOf { cols -> minOf(cols * 14.0 / w, (324 / cols) * 14.0 / h) }
        val width = (w * scale).roundToInt().coerceAtLeast(1)
        val height = (h * scale).roundToInt().coerceAtLeast(1)
        return Grid(ceil(height / 14.0).toInt(), ceil(width / 14.0).toInt(), width, height)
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
              art: List<VerticalText.Box> = emptyList(), artStart: Int = 0, grouped: Boolean = false): List<Region> {
        if (candidates.isEmpty()) return emptyList()
        check(NarModels.verify(root))
        val vocab = JSONObject(NarModels.vocab.file(root).readText()).getJSONArray("characters")
        require(vocab.length() == 6817)
        val chars = List(vocab.length()) { vocab.getString(it) }
        val env = OrtEnvironment.getEnvironment()
        return OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(2)
            options.setInterOpNumThreads(1)
            env.createSession(NarModels.graph.file(root).absolutePath, options).use { session ->
                candidates.mapIndexedNotNull { index, box ->
                    TaskExecution.check()
                    val crop = if (!grouped) box else Rect(box).apply {
                        val pad = (minOf(width(), height()) * .1).roundToInt()
                        inset(-pad, -pad)
                        intersect(0, 0, source.width, source.height)
                    }
                    val g = grid(crop.width(), crop.height())
                    val count = g.rows * g.cols
                    val tensors = mutableMapOf<String, OnnxTensor>()
                    fun input(name: String, values: IntArray) {
                        tensors[name] = OnnxTensor.createTensor(env, IntBuffer.wrap(values), longArrayOf(values.size.toLong()))
                    }
                    try {
                        val bounds = VerticalText.Box(box.left, box.top, box.right, box.bottom)
                        val effect = index >= artStart && bounds in art
                        tensors["P"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(features(source, crop, g, effect)), longArrayOf(count.toLong(), 588))
                        input("R", IntArray(count) { it / g.cols })
                        input("C", IntArray(count) { it % g.cols })
                        input("H", intArrayOf(g.rows))
                        input("W", intArrayOf(g.cols))
                        session.run(tensors).use { result ->
                            val output = result[0] as OnnxTensor
                            val ids = output.longBuffer?.let { b -> LongArray(b.remaining()).also { b.get(it) } }
                                ?: output.intBuffer.let { b -> LongArray(b.remaining()) { b.get().toLong() } }
                            require(ids.size == 65)
                            val text = decode(ids, chars)
                            val valid = if (effect) ArtText.readable(text) else readable(text, bounds in detected)
                            val vertical = if (grouped) bounds.h * 1.45 > bounds.w else null
                            if (valid) Region(box, text, 65f, vertical, effect) else null
                        }
                    } finally { tensors.values.forEach { it.close() } }
                }
            }
        }
    }
}

package com.heihun.pixivplus.core.imagetranslate

import ai.onnxruntime.OnnxTensor
import android.graphics.Bitmap
import com.heihun.pixivplus.core.task.TaskExecution
import java.io.File
import java.nio.FloatBuffer

/** D: manga-text-detector-v0 FP32. No model downloads from this execution path. */
internal object MangaDetector {
    const val BYTES = 38_191_707L
    const val REVISION = "ba686d01c556d4e7c6f382e5d685c7fe75f5dd49"
    val graph = JapaneseModels.Model("best-1024-fp32.onnx", BYTES,
        "cddc342a0e1ada5636a30fbf352c7476e8ca276053d95e630ec4aeb537b3a26a", "mtd-v0/model.onnx")
    val pack = OnnxPack("lordtrilink/manga-text-detector-v0", REVISION, listOf(graph))
    data class Letterbox(val width: Int, val height: Int, val left: Int, val top: Int, val scale: Double)
    fun letterbox(w: Int, h: Int): Letterbox {
        require(w > 0 && h > 0)
        val scale = 1024.0 / maxOf(w, h)
        val u = Math.rint(w * scale).toInt().coerceAtLeast(1)
        val v = Math.rint(h * scale).toInt().coerceAtLeast(1)
        return Letterbox(u, v, (1024 - u) / 2, (1024 - v) / 2, scale)
    }

    private data class Hit(val x: Double, val y: Double, val w: Double, val h: Double, val score: Float)
    fun decode(data: FloatArray, count: Int, width: Int, height: Int): List<VerticalText.Box> {
        require(count in 1..100_000 && data.size == count * 6)
        val pad = letterbox(width, height)
        val hits = (0 until count).mapNotNull { i ->
            val score = maxOf(data[4 * count + i], data[5 * count + i])
            // OpenCV NMS uses strict score > threshold, after the >= candidate mask.
            if (!score.isFinite() || score <= .05f || data[4 * count + i] < data[5 * count + i]) return@mapNotNull null
            val w = data[2 * count + i]; val h = data[3 * count + i]
            if (!w.isFinite() || !h.isFinite() || w <= 0 || h <= 0) return@mapNotNull null
            // Keep FP32 subtraction before promotion, matching PC tensor arithmetic.
            val x = data[i] - w / 2f; val y = data[count + i] - h / 2f
            if (!x.isFinite() || !y.isFinite()) return@mapNotNull null
            Hit(x.toDouble(), y.toDouble(), w.toDouble(), h.toDouble(), score)
        }.sortedByDescending { it.score }
        val keep = mutableListOf<Hit>()
        for (a in hits) {
            TaskExecution.check()
            if (keep.any { b ->
                val inter = maxOf(0.0, minOf(a.x + a.w, b.x + b.w) - maxOf(a.x, b.x)) *
                    maxOf(0.0, minOf(a.y + a.h, b.y + b.h) - maxOf(a.y, b.y))
                inter / (a.w * a.h + b.w * b.h - inter) > .7f
            }) continue
            keep += a
        }
        return keep.mapNotNull { a ->
            fun x(n: Double) = Math.rint((n - pad.left) / pad.scale).toInt().coerceIn(0, width)
            fun y(n: Double) = Math.rint((n - pad.top) / pad.scale).toInt().coerceIn(0, height)
            val box = VerticalText.Box(x(a.x), y(a.y), x(a.x + a.w), y(a.y + a.h))
            box.takeIf { it.w > 0 && it.h > 0 }
        }
    }

    // Only accessed inside the serial OnnxSessions lock.
    private var input: FloatArray? = null
    fun detect(root: File, source: Bitmap): List<VerticalText.Box> =
        OnnxSessions.use(root, graph.file(root), { pack.verify(root) }) { env, session ->
            TaskExecution.check()
            val pad = letterbox(source.width, source.height)
            val scaled = Bitmap.createScaledBitmap(source, pad.width, pad.height, true)
            val pixels = IntArray(pad.width * pad.height)
            try { scaled.getPixels(pixels, 0, pad.width, 0, 0, pad.width, pad.height) }
            finally { if (scaled !== source) scaled.recycle() }
            val data = input ?: FloatArray(3 * 1024 * 1024).also { input = it }
            data.fill(114f / 255f)
            for (c in 0..2) for (y in 0 until pad.height) for (x in 0 until pad.width) {
                data[c * 1024 * 1024 + (y + pad.top) * 1024 + x + pad.left] =
                    (pixels[y * pad.width + x] ushr (16 - 8 * c) and 255) / 255f
            }
            OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, 3, 1024, 1024)).use { tensor ->
                session.run(mapOf(session.inputNames.single() to tensor)).use { outputs ->
                    TaskExecution.check()
                    val output = outputs[0] as OnnxTensor
                    val shape = output.info.shape
                    require(shape.size == 3 && shape[0] == 1L && shape[1] == 6L && shape[2] in 1..100_000)
                    val values = FloatArray(shape[2].toInt() * 6)
                    output.floatBuffer.get(values)
                    decode(values, shape[2].toInt(), source.width, source.height)
                }
            }
        }
}

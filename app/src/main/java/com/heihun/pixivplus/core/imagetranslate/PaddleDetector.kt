package com.heihun.pixivplus.core.imagetranslate

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.config.ConfigStore
import com.heihun.pixivplus.core.imagetranslate.VerticalText.Box
import com.heihun.pixivplus.core.task.TaskExecution
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.roundToInt

/** PP-OCRv5 mobile DB detector. Coordinates returned in working bitmap pixels. */
internal object PaddleDetector {
    const val BYTES = 4_826_518L
    const val REVISION = "e6f4fa85f00e168c862bc462aebca69eef9b3d3d"
    val graph = JapaneseModels.Model("inference.onnx", BYTES,
        "a431985659dc921974177a95adcfbb90fd9e51989a5e04d70d0b75f597b6e61d", "paddle/det.onnx")
    val pack = OnnxPack("PaddlePaddle/PP-OCRv5_mobile_det_onnx", REVISION, listOf(graph))

    fun enabled(root: File, store: ConfigStore) = store.get(ConfigKeys.MANGA_DETECT) && pack.ready(root)

    fun dimensions(width: Int, height: Int, edge: Int = 960): Pair<Int, Int> {
        val scale = edge.toDouble() / maxOf(width, height)
        fun aligned(n: Int) = (n * scale / 32).roundToInt().coerceIn(1, edge / 32) * 32
        return aligned(width) to aligned(height)
    }

    fun features(pixels: IntArray): FloatArray {
        val data = FloatArray(pixels.size * 3)
        val mean = floatArrayOf(.485f, .456f, .406f)
        val std = floatArrayOf(.229f, .224f, .225f)
        // Upstream inference.yml specifies BGR, then normalization and CHW.
        for (c in 0..2) for (i in pixels.indices) {
            val v = (pixels[i] ushr (c * 8)) and 255
            data[c * pixels.size + i] = (v / 255f - mean[c]) / std[c]
        }
        return data
    }

    fun detect(root: File, src: Bitmap, dual: Boolean = false): List<Box> {
        check(pack.verify(root))
        val env = OrtEnvironment.getEnvironment()
        return OrtSession.SessionOptions().use { opts ->
            opts.setIntraOpNumThreads(2)
            opts.setInterOpNumThreads(1)
            env.createSession(graph.file(root).absolutePath, opts).use { session ->
                val primary = pass(src, env, session, 960)
                if (!dual) primary else merge(primary, pass(src, env, session, 1280))
            }
        }
    }

    fun merge(primary: List<Box>, detail: List<Box>): List<Box> = buildList<Box> {
        for (box in primary + detail) {
            if (none { it.duplicates(box) }) add(box)
            if (size == 40) break
        }
    }

    private fun pass(src: Bitmap, env: OrtEnvironment, session: OrtSession, edge: Int): List<Box> {
        TaskExecution.check()
        val (w, h) = dimensions(src.width, src.height, edge)
        val pixels = IntArray(w * h)
        val scaled = Bitmap.createScaledBitmap(src, w, h, true)
        try { scaled.getPixels(pixels, 0, w, 0, 0, w, h) }
        finally { if (scaled !== src) scaled.recycle() }
        val shape = longArrayOf(1, 3, h.toLong(), w.toLong())
        return OnnxTensor.createTensor(env, FloatBuffer.wrap(features(pixels)), shape).use { input ->
            TaskExecution.check()
            session.run(mapOf(session.inputNames.single() to input)).use { outputs ->
                TaskExecution.check()
                val tensor = outputs[0] as OnnxTensor
                val dims = tensor.info.shape
                require(dims.size in 3..4 && dims.dropLast(2).all { it == 1L })
                val mw = dims.last().toInt(); val mh = dims[dims.lastIndex - 1].toInt()
                require(mw in 1..edge && mh in 1..edge)
                val map = FloatArray(mw * mh)
                tensor.floatBuffer.get(map)
                decode(map, mw, mh, src.width, src.height)
            }
        }
    }

    // Axis-aligned approximation of DB contours and unclip for horizontal/vertical crops.
    fun decode(map: FloatArray, w: Int, h: Int, width: Int, height: Int): List<Box> {
        require(w in 1..1280 && h in 1..1280 && map.size == w * h)
        val queue = IntArray(map.size)
        val active = BooleanArray(map.size) { map[it] in .3f..1f }
        val hits = mutableListOf<Pair<Box, Float>>()
        for (start in active.indices) {
            if (!active[start]) continue
            var head = 0; var tail = 0
            var l = w; var t = h; var r = 0; var b = 0
            var score = 0f
            fun add(i: Int) {
                if (active[i]) { active[i] = false; queue[tail++] = i }
            }
            add(start)
            while (head < tail) {
                val i = queue[head++]
                score += map[i]
                val x = i % w; val y = i / w
                l = minOf(l, x); r = maxOf(r, x + 1)
                t = minOf(t, y); b = maxOf(b, y + 1)
                for (yy in maxOf(0, y - 1)..minOf(h - 1, y + 1))
                    for (xx in maxOf(0, x - 1)..minOf(w - 1, x + 1)) add(yy * w + xx)
            }
            val dx = r - l; val dy = b - t
            if (tail < 12 || minOf(dx, dy) < 3 || score / tail < .6f || tail * 6 < dx * dy) continue
            val pad = (1.5 * dx * dy / (2 * (dx + dy))).roundToInt()
            fun x(n: Int) = (n * width.toDouble() / w).roundToInt().coerceIn(0, width)
            fun y(n: Int) = (n * height.toDouble() / h).roundToInt().coerceIn(0, height)
            val box = Box(x(l - pad), y(t - pad), x(r + pad), y(b + pad))
            if (minOf(box.w, box.h) < 6 || box.w * box.h > width * height / 3) continue
            hits += box to score / tail
            if (hits.size == 1000) break
        }
        val selected = mutableListOf<Box>()
        for ((box, _) in hits.sortedByDescending { it.second }) {
            if (selected.none { it.duplicates(box) }) selected.add(box)
            if (selected.size == 40) break
        }
        return selected
    }
}

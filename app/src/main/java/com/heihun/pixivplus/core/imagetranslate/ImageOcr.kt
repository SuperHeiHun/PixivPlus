package com.heihun.pixivplus.core.imagetranslate

import android.graphics.Bitmap
import android.graphics.Rect
import com.googlecode.tesseract.android.TessBaseAPI
import com.heihun.pixivplus.core.task.TaskExecution
import java.io.File

internal data class Region(val box: Rect, val text: String, val confidence: Float, val vertical: Boolean? = null)

internal object ImageOcr {
    private fun Rect.areaBox() = VerticalText.Box(left, top, right, bottom)

    private fun supplement(api: TessBaseAPI, bitmap: Bitmap, regions: MutableList<Region>, retry: MutableList<Rect>,
                           detected: List<VerticalText.Box>, vertical: Boolean) {
        val w = bitmap.width; val h = bitmap.height
        val lines = detected.filter { (it.h > it.w) == vertical }.toMutableList()
        if (vertical) {
            val pixels = IntArray(w * h)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            lines += VerticalText.columns(pixels, w, h).filter { col -> detected.none { col.duplicates(it) } }
        }
        api.setPageSegMode(if (vertical) TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK_VERT_TEXT else TessBaseAPI.PageSegMode.PSM_SINGLE_LINE)
        for (box in lines.filter { col -> regions.none { col.duplicates(it.box.areaBox()) && (col !in detected || it.confidence >= 65f) } }.take(16)) {
            TaskExecution.check()
            retry.add(Rect(box.l, box.t, box.r, box.b))
            val scale = minOf(3, 1200 / maxOf(box.w, box.h), 96 / minOf(box.w, box.h)).coerceAtLeast(1)
            val crop = Bitmap.createBitmap(bitmap, box.l, box.t, box.w, box.h)
            val enlarged = Bitmap.createScaledBitmap(crop, box.w * scale, box.h * scale, true)
            try {
                api.setImage(enlarged)
                val text = api.getUTF8Text()?.filterNot { it.isWhitespace() } ?: continue
                val score = api.meanConfidence().toFloat()
                val minimum = if (box in detected && score >= 60) 1 else 2
                if (score < 42 || text.length !in minimum..160 || text.count { it in 'ぁ'..'ヿ' || it in '一'..'鿿' } < minimum) continue
                val pad = if (box in detected) 0 else box.w / 8
                regions.add(Region(Rect(box.l + pad, box.t, box.r - pad, box.b), text, score))
            } finally {
                if (enlarged !== crop) enlarged.recycle()
                if (crop !== bitmap) crop.recycle()
            }
        }
    }

    fun recognize(root: File, bitmap: Bitmap, mode: OcrMode, detector: Boolean, onFallbackFailure: () -> Unit): List<Region> {
        val nar = mode.nar
        val detected = if (detector) PaddleDetector.detect(root, bitmap) else emptyList()
        val version = mode.version ?: run {
            val w = bitmap.width; val h = bitmap.height
            val pixels = IntArray(w * h)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            val extra = VerticalText.candidates(pixels, w, h).filter { box -> detected.none { it.duplicates(box) } }
            val boxes = (detected + extra).take(40).map { Rect(it.l, it.t, it.r, it.b) }
            TaskExecution.check()
            return group(NarOcr.retry(root, bitmap, boxes, detected), bitmap)
        }
        check(JapaneseModels.verify(root, version))
        val directory = JapaneseModels.directory(root, version)
        val regions = mutableListOf<Region>()
        val retry = detected.map { Rect(it.l, it.t, it.r, it.b) }.toMutableList()
        for (language in listOf("jpn_vert", "jpn")) {
            TaskExecution.check()
            val api = TessBaseAPI()
            try {
                check(api.init(directory.absolutePath, language, TessBaseAPI.OEM_LSTM_ONLY))
                api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
                api.setImage(bitmap)
                val iterator = if (api.getUTF8Text().isNullOrBlank()) null else api.resultIterator
                val level = TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE
                if (iterator != null) try {
                    iterator.begin()
                    do {
                        TaskExecution.check()
                        val confidence = iterator.confidence(level)
                        if (confidence < 45f && !nar) continue
                        val text = iterator.getUTF8Text(level)?.replace("\n", "")?.trim() ?: continue
                        if (text.length !in 2..800 || text.none { it in 'ぁ'..'ヿ' || it in '一'..'鿿' }) continue
                        val box = iterator.getBoundingRect(level) ?: continue
                        if (!box.intersect(0, 0, bitmap.width, bitmap.height) || minOf(box.width(), box.height()) < 8) continue
                        if (box.width() * box.height() > bitmap.width * bitmap.height / 3) continue
                        if (confidence < 65f && nar) retry.add(box)
                        if (confidence < 45f) continue
                        regions.add(Region(box, text, confidence))
                    } while (iterator.next(level))
                } finally { iterator.delete() }
                if (language == "jpn_vert" || detected.isNotEmpty()) supplement(api, bitmap, regions, retry, detected, language == "jpn_vert")
            } finally { api.recycle() }
        }
        if (nar) {
            val candidates = mutableListOf<Rect>()
            for (box in retry) {
                if (regions.any { it.confidence >= 65f && it.box.areaBox().duplicates(box.areaBox()) }) continue
                if (candidates.none { it.areaBox().duplicates(box.areaBox()) }) candidates.add(box)
                if (candidates.size == 24) break
            }
            try { regions.addAll(NarOcr.retry(root, bitmap, candidates, detected)) }
            catch (_: Exception) { TaskExecution.check(); onFallbackFailure() }
            catch (_: LinkageError) { TaskExecution.check(); onFallbackFailure() }
        }
        // Both passes may recognize the same bubble. Keep the more confident reading.
        val selected = mutableListOf<Region>()
        for (region in regions.sortedByDescending { it.confidence }) {
            if (selected.none { it.box.areaBox().duplicates(region.box.areaBox()) }) selected.add(region)
            if (selected.size == 40) break
        }
        return group(selected, bitmap)
    }

    private fun group(input: List<Region>, bitmap: Bitmap): List<Region> {
        val remaining = input.sortedWith(compareBy<Region> { it.box.top }.thenByDescending { it.box.right }).toMutableList()
        val output = mutableListOf<Region>()
        while (remaining.isNotEmpty()) {
            val first = remaining.removeAt(0)
            val vertical = first.box.height() > first.box.width()
            val parts = mutableListOf(first)
            val bounds = Rect(first.box)
            val thickness = minOf(bounds.width(), bounds.height())
            // Merge aligned lines only across a clear gutter; never cross a bubble outline.
            for (next in remaining.toList()) {
                val b = next.box
                if ((b.height() > b.width()) != vertical) continue
                val gap = if (vertical) maxOf(b.left - bounds.right, bounds.left - b.right) else b.top - bounds.bottom
                if (gap !in 0..(thickness / 2)) continue
                val start = if (vertical) maxOf(bounds.top, b.top) else maxOf(bounds.left, b.left)
                val end = if (vertical) minOf(bounds.bottom, b.bottom) else minOf(bounds.right, b.right)
                if (end - start < thickness || end - start < (if (vertical) b.height() else b.width()) * 0.6) continue
                val between = if (vertical) minOf(bounds.right, b.right) else bounds.bottom
                if ((between until between + gap).any { p ->
                        val c = if (vertical) bitmap.getPixel(p, (start + end) / 2) else bitmap.getPixel((start + end) / 2, p)
                        android.graphics.Color.green(c) < 200
                    }) continue
                val union = Rect(bounds).apply { union(b) }
                if (union.width() * union.height() > bitmap.width * bitmap.height / 3 ||
                    (remaining + output).any { it !== next && Rect.intersects(union, it.box) }) continue
                bounds.set(union)
                parts.add(next)
                remaining.remove(next)
            }
            if (vertical) parts.sortByDescending { it.box.right }
            output += Region(bounds, parts.joinToString("") { it.text }, parts.minOf { it.confidence })
        }
        val sorted = mutableListOf<Region>()
        while (output.isNotEmpty()) {
            val top = output.minBy { it.box.top }.box
            val row = output.filter { it.box.top <= top.centerY() }.sortedByDescending { it.box.right }
            sorted.addAll(row)
            output.removeAll(row.toSet())
        }
        return sorted
    }
}

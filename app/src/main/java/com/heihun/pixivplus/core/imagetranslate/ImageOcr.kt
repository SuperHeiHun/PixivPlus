package com.heihun.pixivplus.core.imagetranslate

import android.graphics.Bitmap
import android.graphics.Rect
import com.googlecode.tesseract.android.TessBaseAPI
import com.heihun.pixivplus.core.task.TaskExecution
import java.io.File

internal data class Region(val box: Rect, val text: String, val confidence: Float)

internal object ImageOcr {
    fun recognize(root: File, bitmap: Bitmap): List<Region> {
        check(JapaneseModels.verify(root))
        val regions = mutableListOf<Region>()
        for (language in listOf("jpn_vert", "jpn")) {
            TaskExecution.check()
            val api = TessBaseAPI()
            try {
                check(api.init(root.absolutePath, language, TessBaseAPI.OEM_LSTM_ONLY))
                api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
                api.setImage(bitmap)
                if (api.getUTF8Text().isNullOrBlank()) continue
                val iterator = api.resultIterator ?: continue
                val level = TessBaseAPI.PageIteratorLevel.RIL_PARA
                try {
                    iterator.begin()
                    do {
                        TaskExecution.check()
                        val confidence = iterator.confidence(level)
                        if (confidence < 45f) continue
                        val text = iterator.getUTF8Text(level)?.replace("\n", "")?.trim() ?: continue
                        if (text.length !in 2..800 || text.none { it in 'ぁ'..'ヿ' || it in '一'..'鿿' }) continue
                        val box = iterator.getBoundingRect(level) ?: continue
                        if (!box.intersect(0, 0, bitmap.width, bitmap.height) || minOf(box.width(), box.height()) < 8) continue
                        if (box.width() * box.height() > bitmap.width * bitmap.height / 3) continue
                        regions.add(Region(box, text, confidence))
                    } while (iterator.next(level))
                } finally { iterator.delete() }
            } finally { api.recycle() }
        }
        // Both passes may recognize the same bubble. Keep the more confident reading.
        val selected = mutableListOf<Region>()
        for (region in regions.sortedByDescending { it.confidence }) {
            if (selected.none { Rect.intersects(it.box, region.box) }) selected.add(region)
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

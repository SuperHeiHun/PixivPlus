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
        return selected.sortedWith(compareBy<Region> { it.box.top }.thenByDescending { it.box.right })
    }
}

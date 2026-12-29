package com.heihun.pixivplus.core.imagetranslate

import android.graphics.Bitmap
import android.graphics.Rect
import com.googlecode.tesseract.android.TessBaseAPI
import com.heihun.pixivplus.core.task.TaskExecution
import java.io.File

internal data class Region(val box: Rect, val text: String, val confidence: Float, val vertical: Boolean? = null,
                          val effect: Boolean = false)

internal object ImageOcr {
    private fun Rect.areaBox() = VerticalText.Box(left, top, right, bottom)

    private fun joinLeads(regions: List<Region>, pixels: IntArray, width: Int): List<Region> {
        val result = regions.toMutableList()
        for (body in regions) {
            if (body.effect || body !in result || body.text.count(Char::isLetterOrDigit) < 4) continue
            val left = body.box.areaBox()
            val lead = result.singleOrNull { right ->
                !right.effect && NarBubbles.lead(left, right.box.areaBox(), right.text) { x, y ->
                    val c = pixels[y * width + x]
                    ((c ushr 16 and 255) * 3 + (c ushr 8 and 255) * 6 + (c and 255)) / 10
                }
            } ?: continue
            val joined = Rect(body.box).apply { union(lead.box) }
            if (regions.any { it !== body && it !== lead && Rect.intersects(it.box, joined) }) continue
            result.remove(lead)
            result[result.indexOf(body)] = body.copy(box = joined, text = lead.text + body.text,
                vertical = joined.height() > 1.45 * joined.width())
        }
        return result
    }

    private fun supplement(api: TessBaseAPI, bitmap: Bitmap, regions: MutableList<Region>, retry: MutableList<Rect>,
                           detected: List<VerticalText.Box>, vertical: Boolean, extra: List<VerticalText.Box>, art: List<VerticalText.Box>) {
        val lines = detected.filter { (it.h > it.w) == vertical }.toMutableList()
        if (vertical) lines += extra
        lines += art.filter { (it.h > it.w) == vertical }
        api.setPageSegMode(if (vertical) TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK_VERT_TEXT else TessBaseAPI.PageSegMode.PSM_SINGLE_LINE)
        for (box in lines.filter { col -> regions.none { col.duplicates(it.box.areaBox()) && (col !in detected || it.confidence >= 65f) } }.take(16)) {
            TaskExecution.check()
            retry.add(Rect(box.l, box.t, box.r, box.b))
            val scale = minOf(3, 1200 / maxOf(box.w, box.h), 96 / minOf(box.w, box.h)).coerceAtLeast(1)
            val effect = box in art
            val crop = if (effect) {
                val pixels = IntArray(box.w * box.h)
                bitmap.getPixels(pixels, 0, box.w, box.l, box.t, box.w, box.h)
                ArtText.enhance(pixels)
                Bitmap.createBitmap(pixels, box.w, box.h, Bitmap.Config.ARGB_8888)
            } else Bitmap.createBitmap(bitmap, box.l, box.t, box.w, box.h)
            val enlarged = Bitmap.createScaledBitmap(crop, box.w * scale, box.h * scale, true)
            try {
                api.setImage(enlarged)
                val text = api.getUTF8Text()?.filterNot { it.isWhitespace() } ?: continue
                val score = api.meanConfidence().toFloat()
                val minimum = if (box in detected && score >= 60) 1 else 2
                if (score < 42 || text.length !in minimum..160 || text.count { it in 'ぁ'..'ヿ' || it in '一'..'鿿' } < minimum) continue
                if (effect && (score < 65 || !ArtText.readable(text))) continue
                val pad = if (box in detected || effect) 0 else box.w / 8
                regions.add(Region(Rect(box.l + pad, box.t, box.r - pad, box.b), text, score, vertical, effect))
            } finally {
                if (enlarged !== crop) enlarged.recycle()
                if (crop !== bitmap) crop.recycle()
            }
        }
    }

    fun recognize(root: File, bitmap: Bitmap, mode: OcrMode, detector: DetectorMode, onFallbackFailure: () -> Unit): List<Region> =
        synchronized(ModelStorage.lock) {
        OcrRuntime.prepare(root, *OcrRuntime.required(mode, detector).toTypedArray())
        val nar = mode.nar
        val detected = when (detector) {
            DetectorMode.NONE -> emptyList()
            DetectorMode.PADDLE -> PaddleDetector.detect(root, bitmap, mode == OcrMode.NAR)
            DetectorMode.D -> MangaDetector.detect(root, bitmap)
        }
        if (mode == OcrMode.NAR && detector == DetectorMode.D) {
            val boxes = detected.map { Rect(it.l, it.t, it.r, it.b) }
            return NarOcr.retry(root, bitmap, boxes, detected, grouped = true, directDetector = true)
        }
        val version = mode.version
        val (extra, art) = run {
            val w = bitmap.width; val h = bitmap.height
            val pixels = IntArray(w * h)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            val normal = if (mode.version == null) VerticalText.candidates(pixels, w, h) else VerticalText.columns(pixels, w, h)
            val extra = normal.filter { box -> detected.none { it.duplicates(box) } }
            if (version == null) {
                val groups = NarBubbles.group(pixels, w, h, (detected + extra).take(40))
                val effects = ArtText.candidates(pixels, w, h, groups)
                val boxes = (groups + effects).take(40).map { Rect(it.l, it.t, it.r, it.b) }
                TaskExecution.check()
                val regions = NarOcr.retry(root, bitmap, boxes, groups, effects, groups.size, grouped = true)
                return joinLeads(regions, pixels, w)
                    .sortedWith(compareBy<Region> { it.box.top }.thenByDescending { it.box.right })
            }
            extra to ArtText.candidates(pixels, w, h, detected)
        }
        check(JapaneseModels.verify(root, requireNotNull(version)))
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
                        val suspicious = text.any { it == '�' || it == '□' || it == '|' } ||
                            (text.length <= 2 && maxOf(box.width(), box.height()) > 4 * minOf(box.width(), box.height()))
                        if (nar && (confidence < 65f || suspicious)) retry.add(box)
                        if (confidence < 45f) continue
                        regions.add(Region(box, text, if (nar && suspicious) minOf(confidence, 64f) else confidence))
                    } while (iterator.next(level))
                } finally { iterator.delete() }
                if (language == "jpn_vert" || detected.isNotEmpty() || art.isNotEmpty())
                    supplement(api, bitmap, regions, retry, detected, language == "jpn_vert", extra, art)
            } finally { api.recycle() }
        }
        if (nar) {
            val candidates = mutableListOf<Rect>()
            for (box in retry) {
                if (regions.any { it.confidence >= 65f && it.box.areaBox().duplicates(box.areaBox()) }) continue
                if (candidates.none { it.areaBox().duplicates(box.areaBox()) }) candidates.add(box)
                if (candidates.size == 24) break
            }
            try { regions.addAll(NarOcr.retry(root, bitmap, candidates, detected, art)) }
            catch (_: Exception) { TaskExecution.check(); onFallbackFailure() }
            catch (_: LinkageError) { TaskExecution.check(); onFallbackFailure() }
        }
        // Both passes may recognize the same bubble. Keep the more confident reading.
        val selected = mutableListOf<Region>()
        for (region in regions.sortedWith(compareBy<Region> { it.effect }.thenByDescending { it.confidence })) {
            if (selected.none { it.box.areaBox().duplicates(region.box.areaBox()) }) selected.add(region)
            if (selected.size == 40) break
        }
        return group(selected, bitmap)
    }

    private fun group(all: List<Region>, bitmap: Bitmap): List<Region> {
        val input = all.filterNot { it.effect }
        return BubbleLines.group(input.map { it.box.areaBox() }, bitmap.width, bitmap.height, bitmap::getPixel).map { group ->
            val b = group.bounds
            val parts = group.indices.map(input::get)
            Region(Rect(b.l, b.t, b.r, b.b), parts.joinToString("") { it.text }, parts.minOf { it.confidence }, group.vertical)
        } + all.filter { effect -> effect.effect && input.none { it.box.areaBox().duplicates(effect.box.areaBox()) } }
    }
}

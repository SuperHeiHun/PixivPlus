package com.heihun.pixivplus.core.imagetranslate

import android.graphics.*
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.heihun.pixivplus.core.task.TaskExecution

/** Render once on the work thread; the overlay and PNG export share exactly the same tiles. */
internal class MangaPage(val width: Int, val height: Int, val tiles: List<Tile>, val text: String) {
    data class Tile(val x: Int, val y: Int, val image: Bitmap)

    fun draw(canvas: Canvas, w: Int, h: Int) {
        canvas.save()
        canvas.scale(w.toFloat() / width, h.toFloat() / height)
        for (tile in tiles) canvas.drawBitmap(tile.image, null,
            Rect(tile.x, tile.y, tile.x + tile.image.width, tile.y + tile.image.height), null)
        canvas.restore()
    }

    companion object {
        fun render(bitmap: Bitmap, regions: List<Region>, direction: String = "auto",
                   blocks: List<ImageService.Block>? = null): MangaPage {
            val tiles = regions.mapIndexed { index, region ->
                TaskExecution.check()
                val box = Rect(region.box).apply {
                    if (blocks == null) inset(-2, -2)
                    intersect(0, 0, bitmap.width, bitmap.height)
                }
                val w = box.width(); val h = box.height()
                val src = IntArray(w * h)
                bitmap.getPixels(src, 0, w, box.left, box.top, w, h)
                val patch = if (blocks == null) BubbleMask.repair(src, w, h) else ImageService.patch(blocks[index], src)
                val tile = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                if (patch == null) tile.eraseColor(0xe6ffffff.toInt())
                else tile.setPixels(patch.pixels, 0, w, 0, 0, w, h)
                val text = region.text.trim()
                val vertical = direction == "vertical" || (direction == "auto" && (region.vertical ?: (h > w * 1.25)) &&
                    text.any { it in 'ぁ'..'ヿ' || it in '一'..'鿿' })
                typeset(Canvas(tile), text, patch?.dark == true, vertical)
                Tile(box.left, box.top, tile)
            }
            return MangaPage(bitmap.width, bitmap.height, tiles, regions.joinToString("\n") { it.text })
        }

        private fun typeset(canvas: Canvas, text: String, dark: Boolean, vertical: Boolean) {
            val w = canvas.width - 2; val h = canvas.height - 2
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = if (dark) Color.WHITE else Color.BLACK }
            val glyphs = if (vertical) text.filterNot { it.isWhitespace() }.codePoints().toArray() else IntArray(0)
            fun horizontal() = StaticLayout.Builder.obtain(text, 0, text.length, paint, w)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false).build()
            var low = 1
            var high = minOf(160, w, h)
            while (low < high) {
                val mid = (low + high + 1) / 2
                paint.textSize = mid * 0.9f
                val fits = if (vertical) (w / mid) * (h / mid) >= glyphs.size else horizontal().height <= h
                if (fits) low = mid else high = mid - 1
            }
            paint.textSize = low * 0.9f
            if (!vertical) {
                val layout = horizontal()
                canvas.translate(1f, (canvas.height - layout.height) / 2f)
                layout.draw(canvas)
                return
            }
            paint.textAlign = Paint.Align.CENTER
            val rows = h / low
            val columns = ((glyphs.size + rows - 1) / rows).coerceAtLeast(1)
            val balanced = (glyphs.size + columns - 1) / columns
            val baseline = (canvas.height - (balanced - 1) * low - paint.ascent() - paint.descent()) / 2f
            glyphs.forEachIndexed { index, cp ->
                val glyph = when (cp.toChar()) {
                    '（', '(' -> "︵"; '）', ')' -> "︶"; '「' -> "﹁"; '」' -> "﹂"; '…' -> "︙"
                    else -> String(Character.toChars(cp))
                }
                val x = (canvas.width + (columns - 1) * low) / 2f - index / balanced * low
                canvas.drawText(glyph, x, baseline + index % balanced * low, paint)
            }
        }
    }
}

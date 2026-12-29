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
                   blocks: List<ImageService.Block>? = null, protectArt: Boolean = false): MangaPage {
            val tiles = regions.mapIndexedNotNull { index, region ->
                TaskExecution.check()
                val box = Rect(region.box).apply {
                    if (region.effect && blocks == null) {
                        val b = ArtText.caption(VerticalText.Box(left, top, right, bottom))
                        set(b.l, b.t, b.r, b.b)
                    } else if (blocks == null) {
                        val pad = (minOf(width(), height()) / 8).coerceIn(3, 10)
                        val expanded = Rect(this).apply { inset(-pad, -pad) }
                        if (regions.none { it !== region && Rect.intersects(expanded, it.box) }) set(expanded)
                    }
                    if (!intersect(0, 0, bitmap.width, bitmap.height)) return@mapIndexedNotNull null
                }
                val w = box.width(); val h = box.height()
                if (w <= 0 || h <= 0 || region.text.isBlank()) return@mapIndexedNotNull null
                val src = IntArray(w * h)
                bitmap.getPixels(src, 0, w, box.left, box.top, w, h)
                val patch = when {
                    blocks != null -> ImageService.patch(blocks[index], src)
                    region.effect -> null
                    else -> BubbleMask.repair(src, w, h)
                }
                if (protectArt && !region.effect && patch == null) return@mapIndexedNotNull null
                val tile = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(tile)
                val dark = if (patch == null) {
                    val (color, isDark) = BubbleMask.caption(src)
                    val radius = minOf(w, h) * .12f
                    canvas.drawRoundRect(0f, 0f, w.toFloat(), h.toFloat(), radius, radius,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
                    isDark
                } else {
                    tile.setPixels(patch.pixels, 0, w, 0, 0, w, h)
                    patch.dark
                }
                val text = region.text.trim()
                val vertical = direction == "vertical" || (direction == "auto" &&
                    BubbleLayout.automaticVertical(text, region.vertical ?: (h > w * 1.25)))
                val area = patch?.area ?: BubbleMask.Area(0, 0, w, h)
                canvas.save()
                canvas.clipRect(area.left, area.top, area.right, area.bottom)
                canvas.translate(area.left.toFloat(), area.top.toFloat())
                val fits = typeset(canvas, text, dark, vertical,
                    if (protectArt) maxOf(bitmap.width, bitmap.height) / 148 else 0, area.width, area.height)
                canvas.restore()
                if (!fits) {
                    tile.recycle()
                    return@mapIndexedNotNull null
                }
                Tile(box.left, box.top, tile)
            }
            return MangaPage(bitmap.width, bitmap.height, tiles, regions.joinToString("\n") { it.text })
        }

        private fun typeset(canvas: Canvas, text: String, dark: Boolean, vertical: Boolean, minimum: Int,
                            width: Int, height: Int): Boolean {
            val marginX = BubbleLayout.padding(width); val marginY = BubbleLayout.padding(height)
            val w = width - marginX * 2; val h = height - marginY * 2
            if (w <= 0 || h <= 0 || text.isBlank()) return false
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = if (dark) Color.WHITE else Color.BLACK }
            val glyphs = if (vertical) text.filterNot { it.isWhitespace() }.codePoints().toArray() else IntArray(0)
            fun horizontal() = StaticLayout.Builder.obtain(text, 0, text.length, paint, w)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false)
                .apply {
                    if (android.os.Build.VERSION.SDK_INT >= 29)
                        setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_BALANCED)
                }.setLineSpacing(0f, 1.05f).build()
            var low = 1
            var high = minOf(160, w, h)
            while (low < high) {
                val mid = (low + high + 1) / 2
                paint.textSize = mid * 0.9f
                val fits = if (vertical) (w / mid) * (h / mid) >= glyphs.size else horizontal().let { layout ->
                    layout.height <= h && (0 until layout.lineCount).all { layout.getLineMax(it) <= w }
                }
                if (fits) low = mid else high = mid - 1
            }
            paint.textSize = low * 0.9f
            if (paint.textSize < minimum || low == 1 && vertical && w * h < glyphs.size) return false
            if (!vertical) {
                val layout = horizontal()
                if (layout.height > h || (0 until layout.lineCount).any { layout.getLineMax(it) > w }) return false
                canvas.translate(marginX.toFloat(), (height - layout.height) / 2f)
                layout.draw(canvas)
                return true
            }
            paint.textAlign = Paint.Align.CENTER
            val (step, sizes) = BubbleLayout.fit(glyphs, h, low, minimum, w)
            if (sizes.size.toLong() * step > w || sizes.any { it * step > h }) return false
            low = step
            paint.textSize = step * .9f
            var offset = 0
            sizes.forEachIndexed { column, size ->
                val baseline = (height - (size - 1) * low - paint.ascent() - paint.descent()) / 2f
                repeat(size) { row ->
                val cp = glyphs[offset++]
                val glyph = BubbleLayout.verticalGlyph(cp).let {
                    if (paint.hasGlyph(it)) it else String(Character.toChars(cp))
                }
                val x = (width + (sizes.size - 1) * low) / 2f - column * low
                val corner = BubbleLayout.cornerPunctuation(cp)
                val measured = paint.measureText(glyph)
                val scale = minOf(1f, low * .94f / measured.coerceAtLeast(1f))
                val bounds = Rect()
                paint.getTextBounds(glyph, 0, glyph.length, bounds)
                val half = measured * scale / 2f
                val cellX = (x + if (corner) low * .22f else 0f)
                    .coerceIn(marginX + half, width - marginX - half)
                val desiredY = baseline + row * low - if (corner) low * .22f else 0f
                val minY = marginY - bounds.top.toFloat()
                val maxY = height - marginY - bounds.bottom.toFloat()
                val cellY = if (minY <= maxY) desiredY.coerceIn(minY, maxY) else desiredY
                canvas.save()
                canvas.scale(scale, 1f, cellX, cellY)
                canvas.drawText(glyph, cellX, cellY, paint)
                canvas.restore()
            } }
            return true
        }
    }
}

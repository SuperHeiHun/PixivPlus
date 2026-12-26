package com.heihun.pixivplus.feature.translate

import android.graphics.*
import android.graphics.drawable.Drawable
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View
import android.view.ViewTreeObserver
import android.widget.ImageView
import com.heihun.pixivplus.core.imagetranslate.Region

/** The host owns the source drawable. Only the translated regions live in the overlay. */
internal class ImageTranslationLayer(
    val image: ImageView,
    val source: Drawable,
    bitmap: Bitmap,
    regions: List<Region>
) : Drawable(), ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
    private val widthPx = bitmap.width
    private val heightPx = bitmap.height
    private val matrix = Matrix()
    private val background = Paint()
    private data class Bubble(val rect: Rect, val color: Int, val layout: StaticLayout)
    private val bubbles = regions.map { region ->
        val box = region.box
        val samples = (0..8).flatMap { i ->
            val x = box.left + (box.width() - 1) * i / 8
            val y = box.top + (box.height() - 1) * i / 8
            listOf(bitmap.getPixel(x, box.top), bitmap.getPixel(x, box.bottom - 1),
                bitmap.getPixel(box.left, y), bitmap.getPixel(box.right - 1, y))
        }
        val shade = samples.map { Color.green(it) }.sorted()[samples.size / 2]
        val plain = samples.all { pixel -> listOf(Color.red(pixel), Color.green(pixel), Color.blue(pixel))
            .all { kotlin.math.abs(it - shade) < 32 } }
        val color = if (plain) Color.rgb(shade, shade, shade) else 0xe6ffffff.toInt()
        val text = region.text
        fun layout(size: Int): StaticLayout {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size.toFloat()
                this.color = if (plain && shade < 128) Color.WHITE else Color.BLACK
            }
            return StaticLayout.Builder.obtain(text, 0, text.length, paint, box.width())
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false).build()
        }
        var low = 1
        var high = minOf(160, box.width(), box.height())
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (layout(mid).height <= box.height()) low = mid else high = mid - 1
        }
        Bubble(box, color, layout(low))
    }

    var showing = true
        private set
    var disposed = false
        private set

    init {
        setBounds(0, 0, image.width, image.height)
        image.addOnAttachStateChangeListener(this)
        image.viewTreeObserver.addOnPreDrawListener(this)
        image.overlay.add(this)
    }

    fun toggle() {
        showing = !showing
        if (showing) image.overlay.add(this) else image.overlay.remove(this)
    }

    fun dispose() {
        disposed = true
        image.overlay.remove(this)
        image.removeOnAttachStateChangeListener(this)
        if (image.viewTreeObserver.isAlive) image.viewTreeObserver.removeOnPreDrawListener(this)
    }

    override fun onViewAttachedToWindow(v: View) = Unit
    override fun onViewDetachedFromWindow(v: View) = dispose()

    override fun onPreDraw(): Boolean {
        if (image.drawable !== source || !image.isShown) dispose()
        else if (matrix != image.imageMatrix || bounds.width() != image.width || bounds.height() != image.height) {
            matrix.set(image.imageMatrix)
            setBounds(0, 0, image.width, image.height)
            invalidateSelf()
        }
        return true
    }

    override fun draw(canvas: Canvas) {
        if (image.drawable !== source) return
        val saved = canvas.save()
        canvas.translate(image.paddingLeft.toFloat(), image.paddingTop.toFloat())
        canvas.concat(image.imageMatrix)
        canvas.translate(source.bounds.left.toFloat(), source.bounds.top.toFloat())
        canvas.scale(source.bounds.width().toFloat() / widthPx, source.bounds.height().toFloat() / heightPx)
        for ((box, color, layout) in bubbles) {
            canvas.save()
            canvas.clipRect(box)
            background.color = color
            canvas.drawRect(box, background)
            canvas.translate(box.left.toFloat(), box.exactCenterY() - layout.height / 2f)
            layout.draw(canvas)
            canvas.restore()
        }
        canvas.restoreToCount(saved)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Android") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

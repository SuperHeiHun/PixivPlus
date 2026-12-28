package com.heihun.pixivplus.feature.translate

import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewTreeObserver
import android.widget.ImageView
import com.heihun.pixivplus.core.imagetranslate.MangaPage

/** The host owns the source drawable. Only the translated regions live in the overlay. */
internal class ImageTranslationLayer(
    val image: ImageView,
    val source: Drawable,
    val page: MangaPage
) : Drawable(), ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
    private val matrix = Matrix()
    private val tag = image.tag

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
        if (image.drawable !== source || image.tag != tag || !image.isShown) dispose()
        else if (matrix != image.imageMatrix || bounds.width() != image.width || bounds.height() != image.height) {
            matrix.set(image.imageMatrix)
            setBounds(0, 0, image.width, image.height)
            invalidateSelf()
        }
        return true
    }

    override fun draw(canvas: Canvas) {
        if (disposed || image.drawable !== source || image.tag != tag) return
        val saved = canvas.save()
        canvas.translate(image.paddingLeft.toFloat(), image.paddingTop.toFloat())
        canvas.concat(image.imageMatrix)
        canvas.translate(source.bounds.left.toFloat(), source.bounds.top.toFloat())
        page.draw(canvas, source.bounds.width(), source.bounds.height())
        canvas.restoreToCount(saved)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Android") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

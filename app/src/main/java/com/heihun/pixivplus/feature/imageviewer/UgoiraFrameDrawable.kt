package com.heihun.pixivplus.feature.imageviewer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/** Only bridges cached frames to the host ImageView; the host owns all zoom and gestures. */
internal class UgoiraFrameDrawable(
    private val width: Int,
    private val height: Int,
    private val delays: List<Long>,
    initialFrame: Int,
    private val advanced: (Int) -> Unit,
    private val read: (Int) -> Bitmap?,
    private val failed: (Throwable) -> Unit,
) : Drawable() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var bitmap: Bitmap? = null
    private var index = UgoiraPreviewPolicy.frame(initialFrame, delays.size)
    private var generation = 0
    private var running = false
    private var closed = false
    private val next = Runnable { load() }

    fun resume() {
        if (closed || running) return
        running = true
        load()
    }

    fun pause() {
        running = false
        generation++
        main.removeCallbacks(next)
    }

    fun close() {
        pause()
        closed = true
        worker.shutdownNow()
        bitmap = null
    }

    private fun load() {
        if (!running || closed) return
        val ticket = generation
        val frame = index
        worker.execute {
            try {
                val decoded = read(frame) ?: error("Cached ugoira frame is unavailable: $frame")
                main.post {
                    if (!running || closed || ticket != generation) return@post
                    bitmap = decoded
                    invalidateSelf()
                    index = (frame + 1) % delays.size
                    advanced(index)
                    main.postDelayed(next, delays[frame].coerceAtLeast(1L))
                }
            } catch (t: Throwable) {
                main.post {
                    if (!closed && ticket == generation) {
                        pause()
                        failed(t)
                    }
                }
            }
        }
    }

    override fun draw(canvas: Canvas) { bitmap?.let { canvas.drawBitmap(it, null, bounds, paint) } }
    override fun getIntrinsicWidth() = width
    override fun getIntrinsicHeight() = height
    override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

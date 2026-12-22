package com.heihun.pixivplus.feature.imageviewer

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.os.Bundle
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.TextView
import com.heihun.pixivplus.core.i18n.CommonText as C
import com.heihun.pixivplus.core.util.ReflectUtil as R
import com.heihun.pixivplus.ui.UiKit

/** A second native SurfaceView shares only the completed frames/cache, not the original view. */
internal object UgoiraZoomDialog {
    fun show(source: View, maximum: Float, dialogs: MutableMap<Activity, Dialog>): Boolean {
        val activity = activity(source.context) ?: return false
        if (activity.isFinishing || activity.isDestroyed || dialogs[activity]?.isShowing == true) return false
        val frames = R.readField(source, "h") as? List<*> ?: return false
        val workId = R.readField(source, "g") as? Long ?: return false
        if (frames.isEmpty() || workId <= 0 || !source.isShown) return false
        val player = source.javaClass.getConstructor(Context::class.java).newInstance(activity) as View
        val setFrames = R.findMethod(player.javaClass, "setFrames", List::class.java) ?: return false
        val setId = R.findMethod(player.javaClass, "setWorkId", Long::class.javaPrimitiveType!!) ?: return false
        setFrames.isAccessible = true
        setFrames.invoke(player, frames)
        setId.isAccessible = true
        setId.invoke(player, workId)
        val wasPlaying = R.readField(R.readField(source, "e"), "a") == 1
        val dialog = object : Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen) {
            override fun onCreate(savedInstanceState: Bundle?) {
                super.onCreate(savedInstanceState)
                window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = ZoomContainer(activity, player, maximum)
        val close = TextView(activity).apply {
            text = C.CLOSE()
            textSize = 16f
            setTextColor(Color.WHITE)
            setBackgroundColor(0x99000000.toInt())
            gravity = Gravity.CENTER
            setOnClickListener { dialog.dismiss() }
        }
        root.addView(close, FrameLayout.LayoutParams(UiKit.dp(activity, 80), UiKit.dp(activity, 48), Gravity.TOP or Gravity.END))
        dialog.setContentView(root)
        dialog.setOnDismissListener {
            dialogs.remove(activity)
            // Removing the native SurfaceView stops and joins its renderer via surfaceDestroyed.
            root.removeView(player)
            if (wasPlaying && source.isAttachedToWindow && source.isShown) {
                R.invoke(source, R.findMethod(source.javaClass, "b", Boolean::class.javaPrimitiveType!!), false)
            }
        }
        dialog.show()
        dialogs[activity] = dialog
        R.invoke(source, R.findMethod(source.javaClass, "a", Boolean::class.javaPrimitiveType!!), false)
        return true
    }

    private fun activity(context: Context): Activity? {
        var current = context
        repeat(12) {
            if (current is Activity) return current as Activity
            val next = (current as? ContextWrapper)?.baseContext ?: return null
            if (next === current) return null
            current = next
        }
        return null
    }

    private class ZoomContainer(context: Context, private val player: View, private val maximum: Float) : FrameLayout(context) {
        private var zoom = 1f
        private val scale = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoom = (zoom * detector.scaleFactor).coerceIn(1f, maximum)
                player.scaleX = zoom
                player.scaleY = zoom
                clamp()
                return true
            }
        })
        private val gesture = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true
            override fun onDoubleTap(e: MotionEvent): Boolean {
                zoom = if (zoom > 1f) 1f else minOf(2f, maximum)
                player.scaleX = zoom
                player.scaleY = zoom
                player.translationX = 0f
                player.translationY = 0f
                return true
            }
            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
                if (scale.isInProgress) return false
                player.translationX -= distanceX
                player.translationY -= distanceY
                clamp()
                return true
            }
        })
        init {
            setBackgroundColor(Color.BLACK)
            addView(player, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            // Transparent gesture layer leaves the SurfaceView's native frame renderer untouched.
            addView(View(context).apply {
                contentDescription = "Zoom"
                setOnTouchListener { _, event ->
                    scale.onTouchEvent(event)
                    gesture.onTouchEvent(event)
                    true
                }
            }, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        private fun clamp() {
            val x = width * (zoom - 1f) / 2f
            val y = height * (zoom - 1f) / 2f
            player.translationX = player.translationX.coerceIn(-x, x)
            player.translationY = player.translationY.coerceIn(-y, y)
        }
    }
}

package com.heihun.pixivplus.feature.translate

import android.app.Activity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ImageView
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.config.ImageTranslationPolicy
import com.heihun.pixivplus.core.util.ReflectUtil
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import de.robv.android.xposed.XC_MethodHook
import com.heihun.pixivplus.feature.DiagnosticHookBridge as XposedBridge

/** Observe the native zoom listener without replacing it. Only a completed hold consumes the gesture. */
internal class PreviewHold(private val activity: () -> Activity?) {
    private var pending: Runnable? = null
    private var target: ImageView? = null
    private var x = 0f
    private var y = 0f
    private var consumed = false

    fun cancel() {
        pending?.let { target?.removeCallbacks(it) }
        pending = null
        target = null
        consumed = false
    }

    fun install(host: Host) {
        val mapping = PreviewGestureHostContract.forHost(host.versionName, host.versionCode) ?: return
        if (!mapping.verify(host.classLoader)) return
        val type = ReflectUtil.loadClass(host.classLoader, mapping.listener) ?: return
        val touch = ReflectUtil.findMethod(type, "onTouch", View::class.java, MotionEvent::class.java) ?: return
        XposedBridge.hookMethod(touch, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val image = param.args[0] as? ImageView ?: return
                if (!mapping.owns(param.thisObject, image)) return
                val event = param.args[1] as? MotionEvent ?: return
                val action = event.actionMasked
                if (action == MotionEvent.ACTION_DOWN) {
                    cancel()
                    val owner = activity() ?: return
                    if (owner.javaClass.name != ImageTranslation.FULLSCREEN ||
                        !ImageTranslationPolicy.holdEnabled(ConfigStoreRegistry.store) ||
                        ImageTranslation.current(owner) !== image) return
                    val drawable = image.drawable ?: return
                    val point = floatArrayOf(event.x - image.paddingLeft, event.y - image.paddingTop)
                    val inverse = android.graphics.Matrix()
                    if (!image.imageMatrix.invert(inverse)) return
                    inverse.mapPoints(point)
                    if (!drawable.bounds.contains(point[0].toInt(), point[1].toInt())) return
                    target = image
                    x = event.x; y = event.y
                    val down = event.downTime
                    val hold = Runnable {
                        if (target !== image || activity() !== owner || !image.hasWindowFocus() ||
                            image.drawable !== drawable || ImageTranslation.current(owner) !== image ||
                            !ImageTranslationPolicy.holdEnabled(ConfigStoreRegistry.store)) return@Runnable cancel()
                        val stop = MotionEvent.obtain(down, android.os.SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, x, y, 0)
                        try { image.dispatchTouchEvent(stop) } finally { stop.recycle() }
                        target = image
                        consumed = true
                        image.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        ImageTranslation.tools(owner)
                    }
                    pending = hold
                    image.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                } else if (target === image) {
                    if (consumed) param.result = true
                    if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) cancel()
                    else if (!consumed) {
                        val slop = ViewConfiguration.get(image.context).scaledTouchSlop
                        val dx = event.x - x; val dy = event.y - y
                        if (event.pointerCount != 1 || dx * dx + dy * dy > slop * slop) cancel()
                    }
                }
            }
        })
        ModuleLog.i("PreviewHold", "${host.versionName} exact fullscreen hold listener installed")
    }
}

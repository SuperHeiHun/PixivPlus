package com.heihun.pixivplus.feature.imageviewer

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.Menu
import android.widget.ImageView
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.util.ReflectUtil as R
import de.robv.android.xposed.XC_MethodHook
import com.heihun.pixivplus.feature.DiagnosticHookBridge as XposedBridge
import java.io.Serializable
import java.util.UUID
import java.util.WeakHashMap
import java.lang.ref.WeakReference

/** Cached animation frames inside the verified host fullscreen pager, without a network cover load. */
internal class NativeUgoiraPreview(private val loader: ClassLoader, private val contract: UgoiraHostContract,
    private val enabled: () -> Boolean) {
    private data class Session(
        val id: Long, val cache: Any, val delays: List<Long>, val width: Int, val height: Int,
        val source: WeakReference<View>, val frames: List<*>, val wasPlaying: Boolean,
        var nextFrame: Int,
        var restored: Boolean = false,
    )
    private val sessions = mutableMapOf<String, Session>()
    private val players = WeakHashMap<View, UgoiraFrameDrawable>()
    private val main = Handler(Looper.getMainLooper())
    private val returning = mutableListOf<Session>()

    fun open(source: View, entity: Any): Boolean {
        val activity = activity(source.context) ?: return false
        if (!enabled() || !source.isShown || activity.isFinishing || activity.isDestroyed) return false
        val frames = R.readField(source, "h") as? List<*> ?: return false
        val id = R.readField(source, "g") as? Long ?: return false
        if (frames.isEmpty() || id <= 0) return false
        val cache = R.readField(source, "d") ?: return false
        val delays = frames.map { (R.readField(it, "b") as? Long) ?: return false }
        val width = R.readField(entity, contract.width) as? Int ?: return false
        val height = R.readField(entity, contract.height) as? Int ?: return false
        if (width <= 0 || height <= 0) return false
        // Copy with the host's data-class copy helper. Never mutate the detail page's entity.
        val copy = contract.copyForPreview(entity, UgoiraPreviewPolicy.url(id), loader)
        val token = UUID.randomUUID().toString()
        if (sessions.values.any { it.source.get() === source }) return false
        val lock = R.readField(source, "f") ?: return false
        val session = synchronized(lock) {
            val renderer = R.readField(source, "e") ?: return false
            val state = contract.state(renderer) ?: return false
            val next = R.readField(source, "i") as? Int ?: return false
            // State 4 is the host's explicit pause; lifecycle b(false) cannot resume it.
            contract.setState(renderer, 4)
            Session(id, cache, delays, width, height, WeakReference(source), frames, state == 1,
                UgoiraPreviewPolicy.frame(next, frames.size))
        }
        sessions[token] = session
        try {
            activity.startActivity(Intent().setClassName(activity, ACTIVITY)
                .putExtra("KEY_ILLUST", copy as Serializable).putExtra("KEY_POSITION", 0).putExtra(TOKEN, token))
        } catch (t: Throwable) {
            sessions.remove(token)
            restoreSource(session)
            throw t
        }
        // Also expires abandoned launches; a live activity retains its own session via its intent token.
        main.postDelayed({ if (token !in active.values) sessions.remove(token)?.let(::restoreSource) }, 60_000L)
        return true
    }

    private val active = WeakHashMap<Activity, String>()

    fun hook() {
        // Surface recreation replaces wba. Keep the new renderer paused until the one-shot return.
        XposedBridge.hookAllMethods(Class.forName(contract.renderer, false, loader), "b", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (param.args.firstOrNull() != true) return
                val source = R.readField(param.thisObject, "f") ?: return
                if ((sessions.values + returning).none { !it.restored && it.source.get() === source }) return
                val lock = R.readField(source, "f") ?: return
                synchronized(lock) { contract.setState(param.thisObject, 4) }
            }
        })
        // The static-image save action cannot save a cached frame sequence. Keep saving on detail.
        XposedBridge.hookAllMethods(Class.forName(ACTIVITY, false, loader), "onCreateOptionsMenu", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val owner = param.thisObject as Activity
                if (!owner.intent.hasExtra(TOKEN)) return
                val id = owner.resources.getIdentifier("menu_save_image", "id", owner.packageName)
                if (id != 0) (param.args[0] as Menu).removeItem(id)
            }
        })
        val pager = Class.forName(contract.pager, false, loader)
        XposedBridge.hookAllMethods(pager, "instantiateItem", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val parent = param.args[0] as? ViewGroup ?: return
                val owner = activity(parent.context) ?: return
                if (owner.javaClass.name != ACTIVITY) return
                val token = owner.intent.getStringExtra(TOKEN) ?: return
                val session = sessions[token]
                if (session == null || !enabled()) {
                    // No cached session after process death: close, never substitute a still cover.
                    param.result = View(parent.context).also { parent.addView(it) }
                    owner.finish()
                    return
                }
                try {
                    val urls = R.readField(param.thisObject, "a") as? List<*>
                    check(UgoiraPreviewPolicy.matches(session.id, param.args[1] as Int, urls))
                    val page = Class.forName(contract.page, false, loader).getConstructor(Context::class.java)
                        .newInstance(parent.context) as View
                    val image = page.javaClass.getMethod("getImageView").invoke(page) as ImageView
                    page.javaClass.getMethod("setImageViewTag", Any::class.java).invoke(page, 0)
                    val zoomType = Class.forName(contract.zoom, false, loader)
                    val zoom = zoomType.constructors.single().newInstance(image)
                    val closeType = if (contract.byteState) Byte::class.javaPrimitiveType else Int::class.javaPrimitiveType
                    val variant: Any = if (contract.byteState) contract.closeVariant.toByte() else contract.closeVariant
                    field(zoom, "p", Class.forName(contract.closeListener, false, loader).getConstructor(closeType).newInstance(variant))
                    val drawable = UgoiraFrameDrawable(session.width, session.height, session.delays,
                        session.nextFrame, { session.nextFrame = it }, { index ->
                        R.findMethod(session.cache.javaClass, "b", Int::class.javaPrimitiveType!!, Long::class.javaPrimitiveType!!)
                            ?.apply { isAccessible = true }?.invoke(session.cache, index, session.id) as? Bitmap
                    }, { t -> ModuleLog.w("图片缩放与动图", "native animation preview failed", t); owner.finish() })
                    // Cached frames arrive synchronously during onMeasure, before dimensions exist.
                    // q94.d divides by the then-zero matrix scale and produces infinite zoom limits.
                    // q17's native onLayoutChange initializes FIT_CENTER once layout has finished.
                    image.setImageDrawable(drawable)
                    if (!contract.byteState) image.javaClass.getMethod("b", android.graphics.drawable.Drawable::class.java)
                        .invoke(image, drawable)
                    else {
                        val maxWidth = image.javaClass.getMethod("getMaxBitmapWidth").invoke(image) as Int
                        val maxHeight = image.javaClass.getMethod("getMaxBitmapHeight").invoke(image) as Int
                        if (maxWidth > 0 && maxHeight > 0 &&
                            (drawable.intrinsicWidth > maxWidth || drawable.intrinsicHeight > maxHeight))
                            image.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                    }
                    (R.readField(R.readField(page, "a"), "d") as? View)?.visibility = View.GONE
                    active[owner] = token
                    players[page] = drawable
                    page.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) = drawable.resume()
                        override fun onViewDetachedFromWindow(v: View) { players.remove(v)?.close() }
                    })
                    parent.addView(page)
                    param.result = page
                } catch (t: Throwable) {
                    ModuleLog.w("图片缩放与动图", "creating native animation preview failed", t)
                    param.result = View(parent.context).also { parent.addView(it) }
                    owner.finish()
                }
            }
        })
        for (method in listOf("onStart", "onPause", "onStop", "onDestroy", "onResume")) {
            XposedBridge.hookAllMethods(Activity::class.java, method, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val owner = param.thisObject as? Activity ?: return
                    if (method == "onResume") {
                        // Run after the detail Fragment's own resume callback, not before it.
                        main.post {
                            returning.removeAll { it.source.get() == null || it.restored }
                            returning.toList().filter { it.source.get()?.let { view -> activity(view.context) } === owner }
                                .forEach { restoreSource(it); returning.remove(it) }
                        }
                    }
                    if (owner.javaClass.name != ACTIVITY) return
                    players.entries.toList().filter { activity(it.key.context) === owner }.forEach { (_, player) ->
                        when (method) {
                            "onStart", "onResume" -> if (enabled()) player.resume() else owner.finish()
                            "onPause", "onStop" -> player.pause()
                            "onDestroy" -> player.close()
                        }
                    }
                    if (method == "onDestroy") {
                        val token = active.remove(owner) ?: owner.intent.getStringExtra(TOKEN)
                        if (!owner.isChangingConfigurations) sessions.remove(token)?.let { session ->
                            queueReturn(session)
                        }
                    } else if (method == "onPause" && owner.isFinishing) {
                        sessions[owner.intent.getStringExtra(TOKEN)]?.let { session ->
                            queueReturn(session)
                        }
                    }
                }
            })
        }
    }

    private fun queueReturn(session: Session) {
        if (session.restored || session in returning) return
        returning.add(session)
        // Source resume normally consumes this first. Bound abandoned/recycled sessions as well.
        main.postDelayed({
            if (returning.remove(session)) restoreSource(session)
        }, 60_000L)
    }

    private fun restoreSource(session: Session) {
        if (session.restored) return
        session.restored = true
        try {
            val source = session.source.get() ?: return
            val lock = R.readField(source, "f") ?: return
            synchronized(lock) {
                // A recycled holder must never receive another artwork's playback position.
                if (R.readField(source, "g") != session.id || R.readField(source, "h") !== session.frames) return
                field(source, "i", UgoiraPreviewPolicy.frame(session.nextFrame, session.frames.size))
                val renderer = R.readField(source, "e") ?: return
                contract.setState(renderer, if (session.wasPlaying) {
                    if (source.isShown) 1 else 2
                } else 4)
            }
        } catch (t: Throwable) { ModuleLog.w("图片缩放与动图", "restoring animation position failed", t) }
    }

    fun onConfigChanged() {
        if (!enabled()) active.keys.toList().forEach { it.finish() }
    }

    private fun field(target: Any, name: String, value: Any) {
        checkNotNull(R.findField(target.javaClass, name)).apply { isAccessible = true }.set(target, value)
    }

    private fun activity(context: Context): Activity? {
        var current = context
        repeat(12) {
            if (current is Activity) return current as Activity
            current = (current as? ContextWrapper)?.baseContext ?: return null
        }
        return null
    }

    companion object {
        private const val ACTIVITY = "jp.pxv.android.feature.illustviewer.fullscreen.FullScreenImageActivity"
        private const val TOKEN = "com.heihun.pixivplus.UGOIRA_PREVIEW"
    }
}

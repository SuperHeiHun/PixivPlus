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
import de.robv.android.xposed.XposedBridge
import java.io.Serializable
import java.util.UUID
import java.util.WeakHashMap

/** 6.192.1 FullScreenImageActivity/r94/s35/q17/q94, verified against local host sources. */
internal class NativeUgoiraPreview(private val loader: ClassLoader, private val enabled: () -> Boolean) {
    private data class Session(val id: Long, val cache: Any, val delays: List<Long>, val width: Int, val height: Int)
    private val sessions = mutableMapOf<String, Session>()
    private val players = WeakHashMap<View, UgoiraFrameDrawable>()
    private val main = Handler(Looper.getMainLooper())

    fun open(source: View, entity: Any): Boolean {
        val activity = activity(source.context) ?: return false
        if (!enabled() || !source.isShown || activity.isFinishing || activity.isDestroyed) return false
        val frames = R.readField(source, "h") as? List<*> ?: return false
        val id = R.readField(source, "g") as? Long ?: return false
        if (frames.isEmpty() || id <= 0) return false
        val cache = R.readField(source, "d") ?: return false
        val delays = frames.map { (R.readField(it, "b") as? Long) ?: return false }
        val width = R.readField(entity, "width") as? Int ?: return false
        val height = R.readField(entity, "height") as? Int ?: return false
        if (width <= 0 || height <= 0) return false
        // Copy with the host's data-class copy helper. Never mutate the detail page's entity.
        val copy = checkNotNull(entity.javaClass.declaredMethods.single { it.name == "a" && it.parameterCount == 4 }
            .invoke(null, entity, null, false, 72))
        val token = UUID.randomUUID().toString()
        val meta = Class.forName("jp.pxv.android.domain.commonentity.PixivMetaPageUrl", false, loader)
            .getConstructor(String::class.java).newInstance(UgoiraPreviewPolicy.url(id))
        field(copy, "metaSinglePage", meta)
        field(copy, "pageCount", 1)
        sessions[token] = Session(id, cache, delays, width, height)
        try {
            activity.startActivity(Intent().setClassName(activity, ACTIVITY)
                .putExtra("KEY_ILLUST", copy as Serializable).putExtra("KEY_POSITION", 0).putExtra(TOKEN, token))
        } catch (t: Throwable) {
            sessions.remove(token)
            throw t
        }
        // Also expires abandoned launches; a live activity retains its own session via its intent token.
        main.postDelayed({ if (token !in active.values) sessions.remove(token) }, 60_000L)
        return true
    }

    private val active = WeakHashMap<Activity, String>()

    fun hook() {
        // The static-image save action cannot save a cached frame sequence. Keep saving on detail.
        XposedBridge.hookAllMethods(Class.forName(ACTIVITY, false, loader), "onCreateOptionsMenu", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val owner = param.thisObject as Activity
                if (!owner.intent.hasExtra(TOKEN)) return
                val id = owner.resources.getIdentifier("menu_save_image", "id", owner.packageName)
                if (id != 0) (param.args[0] as Menu).removeItem(id)
            }
        })
        val pager = Class.forName("r94", false, loader)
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
                    val page = Class.forName("s35", false, loader).getConstructor(Context::class.java)
                        .newInstance(parent.context) as View
                    val image = page.javaClass.getMethod("getImageView").invoke(page) as ImageView
                    page.javaClass.getMethod("setImageViewTag", Any::class.java).invoke(page, 0)
                    val zoomType = Class.forName("q17", false, loader)
                    val zoom = zoomType.constructors.single().newInstance(image)
                    field(zoom, "p", Class.forName("r63", false, loader).getConstructor(Int::class.javaPrimitiveType).newInstance(25))
                    val drawable = UgoiraFrameDrawable(session.width, session.height, session.delays, { index ->
                        R.findMethod(session.cache.javaClass, "b", Int::class.javaPrimitiveType!!, Long::class.javaPrimitiveType!!)
                            ?.apply { isAccessible = true }?.invoke(session.cache, index, session.id) as? Bitmap
                    }, { t -> ModuleLog.w("图片缩放与动图", "native animation preview failed", t); owner.finish() })
                    // Cached frames arrive synchronously during onMeasure, before dimensions exist.
                    // q94.d divides by the then-zero matrix scale and produces infinite zoom limits.
                    // q17's native onLayoutChange initializes FIT_CENTER once layout has finished.
                    image.setImageDrawable(drawable)
                    image.javaClass.getMethod("b", android.graphics.drawable.Drawable::class.java)
                        .invoke(image, drawable)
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
        for (method in listOf("onStart", "onStop", "onDestroy")) {
            XposedBridge.hookAllMethods(Activity::class.java, method, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val owner = param.thisObject as? Activity ?: return
                    if (owner.javaClass.name != ACTIVITY) return
                    players.entries.toList().filter { activity(it.key.context) === owner }.forEach { (_, player) ->
                        when (method) {
                            "onStart" -> if (enabled()) player.resume() else owner.finish()
                            "onStop" -> player.pause()
                            else -> player.close()
                        }
                    }
                    if (method == "onDestroy") {
                        val token = active.remove(owner) ?: owner.intent.getStringExtra(TOKEN)
                        if (!owner.isChangingConfigurations) sessions.remove(token)
                    }
                }
            })
        }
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

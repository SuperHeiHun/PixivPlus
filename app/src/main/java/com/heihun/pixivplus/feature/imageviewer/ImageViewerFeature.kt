package com.heihun.pixivplus.feature.imageviewer

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.view.View
import android.widget.ImageButton
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.util.ReflectUtil as R
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.feature.ConfigurableFeature
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Verified against the 6.192.1 q17/q94 zoom controller and detail ugoira holder. */
class ImageViewerFeature : ConfigurableFeature("image_viewer", "图片缩放与动图", ConfigKeys.IMAGE_ZOOM_ENABLED) {
    private data class Zoom(val max: Float, val medium: Float)
    private data class Binding(val model: WeakReference<Any>, var attempted: Boolean = false)
    private val zooms = WeakHashMap<Any, Zoom>()
    private val bindings = WeakHashMap<Any, Binding>()
    private val dialogs = WeakHashMap<Activity, Dialog>()
    private val store get() = ConfigStoreRegistry.store

    override fun hook(host: Host) {
        if (host.versionName != "6.192.1") return
        val controller = R.loadClass(host.classLoader, "q17")
        if (controller != null) {
            XposedBridge.hookAllConstructors(controller, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    captureZoom(param.thisObject)
                }
            })
        }
        val loaded = R.loadClass(host.classLoader, "q94")
        if (loaded != null) XposedBridge.hookAllMethods(loaded, "d", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val zoom = R.readField(param.thisObject, "f") ?: return
                restoreZoom(zoom)
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                if (!param.hasThrowable()) R.readField(param.thisObject, "f")?.let(::captureZoom)
            }
        })
        val holder = R.loadClass(host.classLoader,
            "jp.pxv.android.feature.illustviewer.detail.DetailUgoiraViewHolder") ?: return
        XposedBridge.hookAllMethods(holder, "bind", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) = safely {
                if (param.hasThrowable()) return@safely
                val model = param.args.firstOrNull() ?: return@safely
                val instance = param.thisObject
                bindings[instance] = Binding(WeakReference(model))
                val view = R.readField(instance, "ugoiraView") as? View ?: return@safely
                view.setOnLongClickListener {
                    try {
                        val current = bindings[instance]?.model?.get()
                        val entity = R.readField(current, "c")
                        val id = entity?.let { R.invoke(it, R.findMethod(it.javaClass, "getId")) }
                        if (!store.get(ConfigKeys.UGOIRA_ZOOM_ENABLED) || id != R.readField(view, "g")) false
                        else UgoiraZoomDialog.show(view, maximum(), dialogs)
                    } catch (t: Throwable) {
                        ModuleLog.w(displayName, "opening animation zoom failed", t)
                        false
                    }
                }
            }
        })
        // jc2 variant 1 finishes the preview load and makes the native start button visible.
        val preview = R.loadClass(host.classLoader, "jc2")
        if (preview != null) XposedBridge.hookAllMethods(preview, "e", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) = safely {
                if (R.readField(param.thisObject, "a") != 1) return@safely
                val instance = R.readField(param.thisObject, "c") ?: return@safely
                val model = R.readField(param.thisObject, "b") ?: return@safely
                val start = R.readField(instance, "startButton") as? ImageButton ?: return@safely
                start.post { safely { autoLoad(instance, model, start) } }
                if (!start.isAttachedToWindow) start.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {
                        v.removeOnAttachStateChangeListener(this)
                        v.post { safely { autoLoad(instance, model, start) } }
                    }
                    override fun onViewDetachedFromWindow(v: View) = Unit
                })
            }
        })
        XposedBridge.hookAllMethods(Activity::class.java, "onStop", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                dialogs.remove(param.thisObject as? Activity)?.dismiss()
            }
        })
        ModuleLog.i(displayName, "6.192.1 zoom and ugoira hooks installed")
    }

    private fun autoLoad(holder: Any, model: Any, start: ImageButton) {
        val binding = bindings[holder] ?: return
        if (binding.model.get() !== model || binding.attempted || !start.isShown || !start.isAttachedToWindow) return
        if (!start.getGlobalVisibleRect(android.graphics.Rect())) return
        val restricted = R.readField(holder, "illustDetailRestrictedView") as? View ?: return
        val progress = R.readField(holder, "progressBar") as? View ?: return
        if (restricted.visibility == View.VISIBLE || progress.visibility == View.VISIBLE) return
        if (start.context.checkSelfPermission(android.Manifest.permission.ACCESS_NETWORK_STATE) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) return
        val manager = start.context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return
        if (!ImageViewerPolicy.autoLoad(store.get(ConfigKeys.UGOIRA_AUTO_ENABLED),
                store.get(ConfigKeys.UGOIRA_AUTO_WIFI), store.get(ConfigKeys.UGOIRA_AUTO_MOBILE),
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))) return
        binding.attempted = true
        start.performClick() // Native restriction/event/download path, never an independent request.
    }

    private fun maximum(): Float = if (store.get(ConfigKeys.IMAGE_ZOOM_ENABLED))
        ImageViewerPolicy.normalize(store.get(ConfigKeys.IMAGE_ZOOM_MAX)).toFloat() else 3f

    private fun captureZoom(controller: Any) {
        val max = R.readField(controller, "e") as? Float ?: return
        val medium = R.readField(controller, "d") as? Float ?: return
        zooms[controller] = Zoom(max, medium)
        applyZoom(controller)
    }

    private fun restoreZoom(controller: Any) {
        zooms[controller]?.let { set(controller, "e", it.max); set(controller, "d", it.medium) }
    }

    private fun applyZoom(controller: Any) {
        restoreZoom(controller)
        if (!store.get(ConfigKeys.IMAGE_ZOOM_ENABLED)) return
        val min = R.readField(controller, "c") as? Float ?: return
        val max = maximum().coerceAtLeast(min + 0.1f)
        set(controller, "e", max)
        set(controller, "d", (min + max) / 2f)
    }

    private fun set(target: Any, field: String, value: Float) {
        R.findField(target.javaClass, field)?.apply { isAccessible = true }?.setFloat(target, value)
    }

    override fun onConfigChanged(host: Host) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            zooms.keys.toList().forEach { safely { applyZoom(it) } }
            bindings.entries.toList().forEach { (holder, binding) -> safely {
                val model = binding.model.get() ?: return@safely
                val start = R.readField(holder, "startButton") as? ImageButton ?: return@safely
                autoLoad(holder, model, start)
            } }
            if (!store.get(ConfigKeys.UGOIRA_ZOOM_ENABLED)) {
                dialogs.values.toList().forEach { it.dismiss() }
                dialogs.clear()
            }
        }
    }

    private inline fun safely(block: () -> Unit) {
        try { block() } catch (t: Throwable) { ModuleLog.w(displayName, "image viewer hook failed", t) }
    }
}

package com.heihun.pixivplus.feature.imageviewer

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.view.View
import android.view.ViewTreeObserver
import android.widget.ImageButton
import com.heihun.pixivplus.adapt.HostVersionProfile
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.util.ReflectUtil as R
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.feature.ConfigurableFeature
import de.robv.android.xposed.XC_MethodHook
import com.heihun.pixivplus.feature.DiagnosticHookBridge as XposedBridge
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Static zoom and animation contracts are verified separately for each supported APK. */
class ImageViewerFeature : ConfigurableFeature("image_viewer", "图片缩放与动图", ConfigKeys.IMAGE_ZOOM_ENABLED) {
    private data class Zoom(val max: Float, val medium: Float)
    private data class Binding(val model: WeakReference<Any>, var attempted: Boolean = false,
        var ready: Boolean = false, var held: Boolean = false)
    private val zooms = WeakHashMap<Any, Zoom>()
    private val bindings = WeakHashMap<Any, Binding>()
    private val watched = WeakHashMap<View, Boolean>()
    private var nativePreview: NativeUgoiraPreview? = null
    private lateinit var ugoira: UgoiraHostContract
    private val store get() = ConfigStoreRegistry.store

    override fun hook(host: Host) {
        val profile = HostVersionProfile.forHost(host.versionName, host.versionCode) ?: return
        com.heihun.pixivplus.feature.HookDiagnostics.requireHooks("Image zoom") { hookZoom(host, profile) }
        ugoira = UgoiraHostContract.forHost(host.versionName, host.versionCode) ?: return
        if (!ugoira.verify(host.classLoader)) {
            ModuleLog.w(displayName, "${host.versionName} animation contract unavailable; keeping native behavior")
            return
        }
        com.heihun.pixivplus.feature.HookDiagnostics.requireHooks("Ugoira cache") { UgoiraCacheHook.hook(host.classLoader, ugoira) }
        val nativePreview = NativeUgoiraPreview(host.classLoader, ugoira) { store.get(ConfigKeys.UGOIRA_ZOOM_ENABLED) }
        this.nativePreview = nativePreview
        com.heihun.pixivplus.feature.HookDiagnostics.requireHooks("Native ugoira preview") { nativePreview.hook() }
        // The renderer's b(true) runs before Thread.start on Surface recreation.
        R.loadClass(host.classLoader, ugoira.renderer)?.let { renderer ->
            XposedBridge.hookAllMethods(renderer, "b", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) = safely {
                    if (param.args.firstOrNull() == true) {
                        val view = R.readField(param.thisObject, "f") ?: return@safely
                        bindings.keys.firstOrNull { R.readField(it, "ugoiraView") === view }
                            ?.let(::updatePlayback)
                    }
                }
            })
        }
        R.loadClass(host.classLoader, "jp.pxv.android.feature.illustviewer.detail.UgoiraView")?.let { view ->
            for (method in listOf("setFrames", "b")) XposedBridge.hookAllMethods(view, method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) = safely {
                    if (method == "setFrames") bindings.keys.firstOrNull {
                        R.readField(it, "ugoiraView") === param.thisObject
                    }?.let(::updatePlayback)
                }
                override fun afterHookedMethod(param: MethodHookParam) = safely {
                    bindings.keys.firstOrNull { R.readField(it, "ugoiraView") === param.thisObject }
                        ?.let(::updatePlayback)
                }
            })
        }
        val holder = R.loadClass(host.classLoader,
            "jp.pxv.android.feature.illustviewer.detail.DetailUgoiraViewHolder") ?: return
        XposedBridge.hookAllMethods(holder, "bind", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val model = param.args.firstOrNull()?.takeIf { it.javaClass.name == ugoira.model } ?: return
                bindings[param.thisObject] = Binding(WeakReference(model))
            }
            override fun afterHookedMethod(param: MethodHookParam) = safely {
                if (param.hasThrowable()) return@safely
                val instance = param.thisObject
                watchVisibility(instance)
                val view = R.readField(instance, "ugoiraView") as? View ?: return@safely
                view.setOnLongClickListener {
                    try {
                        val current = bindings[instance]?.model?.get()
                        val entity = R.readField(current, ugoira.modelEntity)
                        val id = entity?.let { R.invoke(it, R.findMethod(it.javaClass, "getId")) }
                        if (!store.get(ConfigKeys.UGOIRA_ZOOM_ENABLED) || id != R.readField(view, "g")) false
                        else nativePreview.open(view, entity ?: return@setOnLongClickListener false)
                    } catch (t: Throwable) {
                        ModuleLog.w(displayName, "opening animation zoom failed", t)
                        false
                    }
                }
            }
        })
        // Native preview completion makes the start button visible; only the old callback is shared.
        val preview = R.loadClass(host.classLoader, ugoira.previewCallback)
        if (preview != null) XposedBridge.hookAllMethods(preview, ugoira.previewMethod, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) = safely {
                if (param.hasThrowable()) return@safely
                if (!ugoira.byteState && R.readField(param.thisObject, "a") != 1) return@safely
                val instance = R.readField(param.thisObject, ugoira.previewHolder) ?: return@safely
                val model = R.readField(param.thisObject, ugoira.previewModel) ?: return@safely
                bindings[instance]?.takeIf { it.model.get() === model }?.ready = true
                val start = R.readField(instance, "startButton") as? ImageButton ?: return@safely
                start.post { safely { autoLoad(instance, model, start) } }
            }
        })
        ModuleLog.i(displayName, "${host.versionName} native ugoira load/cache/playback/preview hooks installed")
        com.heihun.pixivplus.feature.HookDiagnostics.installed()
    }

    private fun hookZoom(host: Host, profile: HostVersionProfile) {
        val controller = R.loadClass(host.classLoader, profile.zoomController) ?: return
        if (listOf("c", "d", "e").any { R.findField(controller, it)?.type != Float::class.javaPrimitiveType }) return
        val loaded = R.loadClass(host.classLoader, profile.imageLoaded) ?: return
        if (R.findField(loaded, "f")?.type != controller) return
        val callback = loaded.declaredMethods.singleOrNull {
            it.name == profile.imageLoadedMethod && it.parameterCount == 2 &&
                it.parameterTypes[0] == Any::class.java && it.returnType == Void.TYPE
        } ?: return
        XposedBridge.hookAllConstructors(controller, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (!param.hasThrowable()) safely { captureZoom(param.thisObject) }
            }
        })
        XposedBridge.hookMethod(callback, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) = safely {
                R.readField(param.thisObject, "f")?.let(::restoreZoom)
            }
            override fun afterHookedMethod(param: MethodHookParam) = safely {
                if (!param.hasThrowable()) R.readField(param.thisObject, "f")?.let(::captureZoom)
            }
        })
        ModuleLog.i(displayName, "${host.versionName} image zoom hooks installed")
    }

    private fun watchVisibility(holder: Any) {
        val item = R.readField(holder, "itemView") as? View ?: return
        if (watched.put(item, true) != null) return
        val reference = WeakReference(holder)
        var posted = false
        val check = Runnable {
            posted = false
            safely {
                val current = reference.get() ?: return@safely
                updatePlayback(current)
                val model = bindings[current]?.model?.get() ?: return@safely
                val start = R.readField(current, "startButton") as? ImageButton ?: return@safely
                autoLoad(current, model, start)
            }
        }
        val listener = ViewTreeObserver.OnPreDrawListener {
            // Sliding a preloaded page does not necessarily rebind or reattach its holder.
            if (!posted) { posted = true; item.post(check) }
            true
        }
        var observer: ViewTreeObserver? = null
        fun attach() {
            observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(listener)
            observer = item.viewTreeObserver.also { it.addOnPreDrawListener(listener) }
            item.post(check)
        }
        item.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = attach()
            override fun onViewDetachedFromWindow(v: View) {
                observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(listener)
                observer = null
                item.removeCallbacks(check)
                posted = false
                reference.get()?.let { safely { updatePlayback(it, detached = true) } }
            }
        })
        if (item.isAttachedToWindow) attach()
    }

    private fun autoLoad(holder: Any, model: Any, start: ImageButton) {
        val binding = bindings[holder] ?: return
        if (binding.model.get() !== model || !binding.ready || binding.attempted ||
            start.visibility != View.VISIBLE || !start.isAttachedToWindow ||
            start.windowVisibility != View.VISIBLE || !start.hasWindowFocus()) return
        val item = R.readField(holder, "itemView") as? View ?: return
        if (!isLoadTarget(item, model)) return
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
        if (!start.performClick()) binding.attempted = false // Native download path only.
    }

    private fun updatePlayback(holder: Any, detached: Boolean = false) {
        val binding = bindings[holder] ?: return
        if (!binding.attempted) return // Do not change manually loaded host animations.
        val item = R.readField(holder, "itemView") as? View ?: return
        val view = R.readField(holder, "ugoiraView") ?: return
        val foreground = !detached && item.isAttachedToWindow && item.isShown && item.hasWindowFocus() &&
            item.windowVisibility == View.VISIBLE && isForeground(item)
        val lock = R.readField(view, "f") ?: return
        synchronized(lock) {
            val renderer = R.readField(view, "e") ?: return
            val state = ugoira.state(renderer) ?: return
            if (!foreground && state == 1) {
                ugoira.setState(renderer, 2)
                binding.held = true
            } else if (foreground && binding.held) {
                if (state == 2) ugoira.setState(renderer, 1)
                binding.held = false // State 4 remains an explicit user/preview pause.
            }
        }
    }

    private fun isForeground(item: View): Boolean {
        val visible = android.graphics.Rect()
        return item.getGlobalVisibleRect(visible) && UgoiraPreviewPolicy.foreground(item.width, visible.width())
    }

    private fun isLoadTarget(item: View, model: Any): Boolean {
        var parent = item.parent
        while (parent is View) {
            if (parent.javaClass.name == "androidx.viewpager.widget.ViewPager") {
                val pager = parent
                val adapter = R.invoke(pager, R.findMethod(pager.javaClass, "getAdapter")) ?: return false
                // a54.h is the host's actual artwork order; never instantiate extra Fragments.
                val works = R.readField(adapter, "h") as? List<*> ?: return false
                val current = R.invoke(pager, R.findMethod(pager.javaClass, "getCurrentItem")) as? Int ?: return false
                if (model.javaClass.name != ugoira.model) return false
                val entity = R.readField(model, ugoira.modelEntity) ?: return false
                val id = R.invoke(entity, R.findMethod(entity.javaClass, "getId")) as? Long ?: return false
                if (id <= 0 || current !in works.indices) return false
                return (maxOf(0, current - 1)..minOf(works.lastIndex, current + 1)).any { index ->
                    val work = works[index] ?: return@any false
                    (index == current || store.get(ConfigKeys.UGOIRA_PRELOAD)) &&
                        UgoiraPreviewPolicy.loadTarget(current, index, works.size) &&
                        R.invoke(work, R.findMethod(work.javaClass, "getId")) == id
                }
            }
            parent = parent.parent
        }
        // Single-artwork details have no horizontal pager and retain the visible-page check.
        val visible = android.graphics.Rect()
        return item.getGlobalVisibleRect(visible) && UgoiraPreviewPolicy.foreground(item.width, visible.width())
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
            nativePreview?.onConfigChanged()
            zooms.keys.toList().forEach { safely { applyZoom(it) } }
            bindings.entries.toList().forEach { (holder, binding) -> safely {
                val model = binding.model.get() ?: return@safely
                val start = R.readField(holder, "startButton") as? ImageButton ?: return@safely
                autoLoad(holder, model, start)
            } }
        }
    }

    private inline fun safely(block: () -> Unit) {
        try { block() } catch (t: Throwable) { ModuleLog.w(displayName, "image viewer hook failed", t) }
    }
}

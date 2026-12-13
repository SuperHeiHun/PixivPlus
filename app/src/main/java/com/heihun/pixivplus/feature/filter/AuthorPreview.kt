package com.heihun.pixivplus.feature.filter

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.net.AuthorPreviewPolicy
import com.heihun.pixivplus.core.util.ReflectUtil
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.WeakHashMap

/** 黑名单发起的一次作者页会话；凭证只在内存，响应放行必须同时匹配请求来源与活跃页面。 */
internal object AuthorPreview {
    private const val PROFILE = "jp.pxv.android.feature.userprofile.activity.UserProfileActivity"
    private const val EXTRA = "pixivplus_author_preview_token"
    private val detailPages = setOf("jp.pxv.android.feature.illustviewer.detail.IllustDetailSingleActivity",
        "jp.pxv.android.feature.illustviewer.detail.IllustDetailPagerActivity",
        "jp.pxv.android.feature.novelviewer.noveltext.NovelTextActivity")
    private data class Pending(val nonce: String, val author: Long, val time: Long)
    private data class Lease(val session: Long, val author: Long)
    private var pending: Pending? = null
    private var sequence = 0L
    private var current: Lease? = null
    private var owner = WeakReference<Activity>(null)
    private var active = false
    private var creating = false
    private var installed = false
    private var viewModel = WeakReference<Any>(null)
    private var continuationType: Class<*>? = null
    private val requestOrigin = ThreadLocal<Lease?>()
    private val calls = WeakHashMap<Any, Lease>()
    private val bodies = WeakHashMap<Any, Lease>()

    fun install(host: Host) {
        if (installed || host.versionName != "6.192.1") return
        val application = host.application ?: return
        val profile = ReflectUtil.loadClass(host.classLoader, PROFILE) ?: return
        val create = ReflectUtil.findMethod(profile, "onCreate", Bundle::class.java) ?: return
        val client = ReflectUtil.loadClass(host.classLoader, "okhttp3.OkHttpClient") ?: return
        val call = ReflectUtil.loadClass(host.classLoader, "okhttp3.internal.connection.RealCall") ?: return
        val newCall = client.declaredMethods.firstOrNull { it.name == "newCall" && it.parameterCount == 1 } ?: return
        val response = call.declaredMethods.firstOrNull {
            it.name == "getResponseWithInterceptorChain\$okhttp" && it.parameterCount == 0
        } ?: return
        val retrofitCall = ReflectUtil.loadClass(host.classLoader, "bo6") ?: return
        val createCall = ReflectUtil.findMethod(retrofitCall, "a") ?: return
        val profileModel = ReflectUtil.findMethod(profile, "m") ?: return
        continuationType = ReflectUtil.loadClass(host.classLoader, "bm1") ?: return
        XposedBridge.hookMethod(profileModel, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                synchronized(this@AuthorPreview) {
                    if (owner.get() === param.thisObject && param.result != null) viewModel = WeakReference(param.result)
                }
            }
        })
        // Retrofit 保存的最后一个参数是原始 Continuation，先验证它归属该作者页再创建 Call。
        XposedBridge.hookMethod(createCall, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                param.setObjectExtra(EXTRA, requestOrigin.get())
                requestOrigin.remove()
                val args = ReflectUtil.readField(param.thisObject, "c") as? Array<*> ?: return
                val origin = args.lastOrNull() ?: return
                synchronized(this@AuthorPreview) {
                    val lease = current ?: return
                    if (eligible() && belongsToPage(origin)) requestOrigin.set(lease)
                }
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                val previous = param.getObjectExtra(EXTRA) as? Lease
                if (previous == null) requestOrigin.remove() else requestOrigin.set(previous)
            }
        })
        XposedBridge.hookMethod(create, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                val nonce = activity.intent?.getStringExtra(EXTRA) ?: return
                activity.intent.removeExtra(EXTRA)
                synchronized(this@AuthorPreview) {
                    val ticket = pending
                    pending = null
                    if (ticket == null || nonce != ticket.nonce || SystemClock.elapsedRealtime() - ticket.time > 10000 ||
                        activity.intent.getLongExtra("USER_ID", -1) != ticket.author) return
                    clearSession()
                    current = Lease(++sequence, ticket.author)
                    owner = WeakReference(activity)
                    creating = true
                }
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                synchronized(this@AuthorPreview) {
                    if (owner.get() !== param.thisObject) return
                    creating = false
                    if (param.hasThrowable()) clearSession()
                }
            }
        })
        XposedBridge.hookMethod(newCall, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val request = param.args[0] ?: return
                val url = read(request, "url")?.toString() ?: return
                val author = AuthorPreviewPolicy.requestAuthor(read(request, "method") as? String ?: return, url) ?: return
                synchronized(this@AuthorPreview) {
                    val lease = current ?: return
                    if (requestOrigin.get() == lease && author == lease.author && eligible()) param.setObjectExtra(EXTRA, lease)
                }
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                val lease = param.getObjectExtra(EXTRA) as? Lease ?: return
                val result = param.result ?: return
                synchronized(this@AuthorPreview) { if (valid(lease)) calls[result] = lease }
            }
        })
        XposedBridge.hookMethod(response, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val result = param.result ?: return
                val lease = synchronized(this@AuthorPreview) { calls.remove(param.thisObject) } ?: return
                val request = read(result, "request") ?: return
                if (AuthorPreviewPolicy.requestAuthor(read(request, "method") as? String ?: return,
                        read(request, "url")?.toString() ?: return) != lease.author) return
                val body = read(result, "body") ?: return
                synchronized(this@AuthorPreview) { if (valid(lease)) bodies[body] = lease }
            }
        })
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) = synchronized(this@AuthorPreview) {
                if (owner.get() === activity) {
                    if (ReflectUtil.readField(activity, "s") == current?.author) active = true else clearSession()
                } else if (current != null && activity.javaClass.name !in detailPages) clearSession()
            }
            override fun onActivityPaused(activity: Activity) = synchronized(this@AuthorPreview) {
                if (owner.get() === activity) active = false
            }
            override fun onActivityDestroyed(activity: Activity) = synchronized(this@AuthorPreview) {
                if (owner.get() === activity) clearSession()
            }
            override fun onActivityCreated(activity: Activity, state: Bundle?) { }
            override fun onActivityStarted(activity: Activity) { }
            override fun onActivityStopped(activity: Activity) { }
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) { }
        })
        installed = true
        ModuleLog.i("AuthorPreview", "scoped author profile preview hooks installed")
    }

    fun open(activity: Activity, author: Long): Boolean {
        if (!installed || author <= 0 || activity.isFinishing || activity.isDestroyed) return false
        val nonce = UUID.randomUUID().toString()
        synchronized(this) { pending = Pending(nonce, author, SystemClock.elapsedRealtime()) }
        return try {
            activity.startActivity(Intent().setClassName(Host.PACKAGE, PROFILE)
                .putExtra("USER_ID", author).putExtra(EXTRA, nonce))
            true
        } catch (t: Exception) {
            synchronized(this) { if (pending?.nonce == nonce) pending = null }
            ModuleLog.w("AuthorPreview", "profile launch failed", t)
            false
        }
    }

    @Synchronized fun responseAuthor(body: Any): Long? = findLease(body, 0)?.takeIf { valid(it) }?.author
    /** Retrofit 等包装器仍委托原 ResponseBody；只沿该类型字段查找，找不到则不放行。 */
    private fun findLease(body: Any, depth: Int): Lease? {
        bodies[body]?.let { return it }
        if (depth >= 3) return null
        var type: Class<*>? = body.javaClass
        while (type != null && type.name != "java.lang.Object") {
            for (field in type.declaredFields) {
                if (java.lang.reflect.Modifier.isStatic(field.modifiers) || field.type.name != "okhttp3.ResponseBody") continue
                val child = try { field.isAccessible = true; field.get(body) } catch (_: Exception) { null }
                if (child != null && child !== body) findLease(child, depth + 1)?.let { return it }
            }
            type = type.superclass
        }
        return null
    }
    @Synchronized fun clear() { pending = null; clearSession() }
    private fun read(value: Any, method: String) = ReflectUtil.invoke(value, ReflectUtil.findMethod(value.javaClass, method))
    private fun belongsToPage(origin: Any): Boolean {
        val page = owner.get() ?: return false
        val continuation = continuationType ?: return false
        return com.heihun.pixivplus.core.net.AuthorPreviewOrigin.belongs(origin, isOwner = { value ->
            value === viewModel.get() || value === page ||
                (isFragment(value.javaClass) && read(value, "getActivity") === page)
        }, children = { value ->
            if (!continuation.isInstance(value)) emptyList() else {
                val found = ArrayList<Any>()
                read(value, "getCompletion")?.let { found.add(it) }
                var type: Class<*>? = value.javaClass
                while (type != null && type.name != "java.lang.Object") {
                    for (field in type.declaredFields) {
                        if (java.lang.reflect.Modifier.isStatic(field.modifiers) || field.type.isPrimitive) continue
                        val child = try { field.isAccessible = true; field.get(value) } catch (_: Exception) { null } ?: continue
                        if (continuation.isInstance(child) || child === viewModel.get() || child === page || isFragment(child.javaClass)) found.add(child)
                    }
                    type = type.superclass
                }
                found
            }
        })
    }
    private fun isFragment(clazz: Class<*>): Boolean {
        var type: Class<*>? = clazz
        while (type != null) {
            if (type.name == "androidx.fragment.app.Fragment") return true
            type = type.superclass
        }
        return false
    }
    private fun eligible(): Boolean {
        val page = owner.get() ?: return false
        return (active || creating) && !page.isFinishing && !page.isDestroyed
    }
    private fun valid(lease: Lease) = AuthorPreviewPolicy.canUse(lease.session, current?.session,
        lease.author, current?.author, eligible())
    private fun clearSession() {
        current = null; owner.clear(); viewModel.clear(); active = false; creating = false; calls.clear(); bodies.clear()
    }
}

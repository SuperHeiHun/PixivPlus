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
import com.heihun.pixivplus.feature.DiagnosticHookBridge as XposedBridge
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.WeakHashMap

/** 黑名单发起的一次作者页会话；凭证只在内存，响应放行必须同时匹配请求来源与活跃页面。 */
internal object AuthorPreview {
    private const val PROFILE = "jp.pxv.android.feature.userprofile.activity.UserProfileActivity"
    private const val EXTRA = "pixivplus_author_preview_token"
    private const val WORKS_EXTRA = "pixivplus_author_preview_works_token"
    private val detailPages = setOf("jp.pxv.android.feature.illustviewer.detail.IllustDetailSingleActivity",
        "jp.pxv.android.feature.illustviewer.detail.IllustDetailPagerActivity",
        "jp.pxv.android.feature.novelviewer.noveltext.NovelTextActivity")
    private data class Pending(val nonce: String, val author: Long, val time: Long)
    private data class Lease(val session: Long, val author: Long)
    internal data class PagePermit(val session: Long, val author: Long)
    private data class RequestLease(val session: Long, val author: Long, val page: WeakReference<Activity>)
    private class PageState(var creating: Boolean = true, var active: Boolean = false,
        var model: WeakReference<Any> = WeakReference(null))
    private data class WorksTicket(val nonce: String, val lease: Lease, val source: WeakReference<Activity>, val time: Long)
    private var pending: Pending? = null
    private var sequence = 0L
    private var current: Lease? = null
    private var owner = WeakReference<Activity>(null)
    private val pages = WeakHashMap<Activity, PageState>()
    private var foreground = WeakReference<Activity>(null)
    private var worksTicket: WorksTicket? = null
    private var installed = false
    private var continuationType: Class<*>? = null
    private val requestOrigin = ThreadLocal<RequestLease?>()
    private val calls = WeakHashMap<Any, RequestLease>()
    private val bodies = WeakHashMap<Any, RequestLease>()

    fun install(host: Host) {
        if (installed) return
        val contract = FilterHostContract.forHost(host.versionName, host.versionCode) ?: return
        val application = host.application ?: return
        val profile = ReflectUtil.loadClass(host.classLoader, PROFILE) ?: return
        val create = ReflectUtil.findMethod(profile, "onCreate", Bundle::class.java) ?: return
        val client = ReflectUtil.loadClass(host.classLoader, "okhttp3.OkHttpClient") ?: return
        val call = ReflectUtil.loadClass(host.classLoader, "okhttp3.internal.connection.RealCall") ?: return
        val newCall = client.declaredMethods.firstOrNull { it.name == "newCall" && it.parameterCount == 1 } ?: return
        val response = call.declaredMethods.firstOrNull {
            it.name == "getResponseWithInterceptorChain\$okhttp" && it.parameterCount == 0
        } ?: return
        val retrofitCall = ReflectUtil.loadClass(host.classLoader, contract.retrofitCall) ?: return
        val createCall = ReflectUtil.findMethod(retrofitCall, contract.createCall)?.takeIf {
            it.returnType.name == "okhttp3.Call" } ?: return
        if (ReflectUtil.findField(retrofitCall, "c")?.type != Array<Any>::class.java) return
        val profileModel = ReflectUtil.findMethod(profile, contract.profileModel)?.takeIf {
            it.returnType.name == contract.profileModelClass } ?: return
        if (ReflectUtil.findField(profile, contract.profileUid)?.type != Long::class.javaPrimitiveType) return
        val works = ReflectUtil.loadClass(host.classLoader, AuthorPreviewPolicy.WORKS_ACTIVITY) ?: return
        val worksCreate = ReflectUtil.findMethod(works, "onCreate", Bundle::class.java) ?: return
        continuationType = ReflectUtil.loadClass(host.classLoader, contract.continuation) ?: return
        XposedBridge.hookMethod(profileModel, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                synchronized(this@AuthorPreview) {
                    val state = pages[param.thisObject] ?: return
                    if (param.result != null) state.model = WeakReference(param.result)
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
                    val page = foreground.get() ?: return
                    if (eligible(page) && belongsToPage(origin, page)) requestOrigin.set(RequestLease(lease.session, lease.author, WeakReference(page)))
                }
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                val previous = param.getObjectExtra(EXTRA) as? RequestLease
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
                    pages[activity] = PageState()
                    foreground = WeakReference(activity)
                }
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                synchronized(this@AuthorPreview) {
                    if (owner.get() !== param.thisObject) return
                    pages[param.thisObject]?.creating = false
                    if (param.hasThrowable()) clearSession()
                }
            }
        })
        // 只有从已授权根作者页发出的精确同 UID 全部作品跳转能继承会话。
        val start = Activity::class.java.getDeclaredMethod("startActivity", Intent::class.java, Bundle::class.java)
        XposedBridge.hookMethod(start, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val source = param.thisObject as? Activity ?: return
                val intent = param.args[0] as? Intent ?: return
                synchronized(this@AuthorPreview) {
                    val lease = current ?: return
                    if (!canLaunchWorks(source, intent, lease)) return
                    val nonce = UUID.randomUUID().toString()
                    worksTicket = WorksTicket(nonce, lease, WeakReference(source), SystemClock.elapsedRealtime())
                    intent.putExtra(WORKS_EXTRA, nonce)
                    param.setObjectExtra(WORKS_EXTRA, nonce)
                }
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                if (!param.hasThrowable()) return
                val nonce = param.getObjectExtra(WORKS_EXTRA) as? String ?: return
                (param.args[0] as? Intent)?.removeExtra(WORKS_EXTRA)
                synchronized(this@AuthorPreview) { if (worksTicket?.nonce == nonce) worksTicket = null }
            }
        })
        XposedBridge.hookMethod(worksCreate, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                val intent = activity.intent ?: return
                val nonce = intent.getStringExtra(WORKS_EXTRA) ?: return
                intent.removeExtra(WORKS_EXTRA)
                synchronized(this@AuthorPreview) {
                    val ticket = worksTicket ?: return
                    if (ticket.nonce != nonce) return
                    worksTicket = null
                    val source = ticket.source.get() ?: return
                    if (source !== owner.get() || source.isFinishing || source.isDestroyed ||
                        SystemClock.elapsedRealtime() - ticket.time !in 0L..10000L ||
                        !AuthorPreviewPolicy.canEnterWorks(ticket.lease.session, current?.session, ticket.lease.author,
                            intent.getLongExtra("USER_ID", -1), activity.javaClass.name, workType(intent), true)) return
                    pages[activity] = PageState()
                    foreground = WeakReference(activity)
                }
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                synchronized(this@AuthorPreview) {
                    pages[param.thisObject]?.creating = false
                    if (param.hasThrowable()) {
                        pages.remove(param.thisObject)
                        if (foreground.get() === param.thisObject) foreground.clear()
                    }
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
                    val origin = requestOrigin.get() ?: return
                    if (valid(origin) && author == lease.author) param.setObjectExtra(EXTRA, origin)
                }
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                val lease = param.getObjectExtra(EXTRA) as? RequestLease ?: return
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
                val state = pages[activity]
                if (state != null) {
                    val sameAuthor = if (owner.get() === activity) ReflectUtil.readField(activity, contract.profileUid) == current?.author
                        else AuthorPreviewPolicy.canEnterWorks(current?.session ?: 0, current?.session, current?.author ?: 0,
                            activity.intent.getLongExtra("USER_ID", -1), activity.javaClass.name, workType(activity.intent), true)
                    if (sameAuthor) { state.active = true; foreground = WeakReference(activity) } else clearSession()
                } else if (current != null && activity.javaClass.name !in detailPages) clearSession()
            }
            override fun onActivityPaused(activity: Activity) = synchronized(this@AuthorPreview) {
                pages[activity]?.active = false
                if (foreground.get() === activity) foreground.clear()
            }
            override fun onActivityDestroyed(activity: Activity) = synchronized(this@AuthorPreview) {
                if (owner.get() === activity) clearSession() else {
                    pages.remove(activity)
                    if (foreground.get() === activity) foreground.clear()
                }
            }
            override fun onActivityCreated(activity: Activity, state: Bundle?) { }
            override fun onActivityStarted(activity: Activity) { }
            override fun onActivityStopped(activity: Activity) { }
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) { }
        })
        installed = true
        ModuleLog.i("AuthorPreview", "${host.versionName} scoped author profile preview hooks installed")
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
    private fun findLease(body: Any, depth: Int): RequestLease? {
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
    /** 只供详情遮罩继承已确认的页面权限，不用于扩大网络接口豁免。 */
    @Synchronized fun pagePermit(page: Activity): PagePermit? = current?.takeIf { eligible(page) }
        ?.let { PagePermit(it.session, it.author) }
    @Synchronized fun retainsPermit(page: Activity, permit: PagePermit): Boolean {
        val root = owner.get() ?: return false
        return current?.session == permit.session && current?.author == permit.author && pages.containsKey(page) &&
            !root.isFinishing && !root.isDestroyed && !page.isFinishing && !page.isDestroyed
    }
    private fun read(value: Any, method: String) = ReflectUtil.invoke(value, ReflectUtil.findMethod(value.javaClass, method))
    private fun belongsToPage(origin: Any, page: Activity): Boolean {
        val viewModel = pages[page]?.model ?: return false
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
    private fun workType(intent: Intent): String? = (intent.getSerializableExtra("WORK_TYPE") as? Enum<*>)?.name
    private fun canLaunchWorks(source: Activity, intent: Intent, lease: Lease): Boolean =
        intent.component?.packageName == Host.PACKAGE && intent.selector == null &&
            AuthorPreviewPolicy.canEnterWorks(lease.session, current?.session, lease.author,
                intent.getLongExtra("USER_ID", -1), intent.component?.className, workType(intent),
                source === owner.get() && foreground.get() === source && pages[source]?.active == true && eligible(source))
    private fun eligible(page: Activity): Boolean {
        val root = owner.get() ?: return false
        val state = pages[page] ?: return false
        return (state.active || state.creating) && foreground.get() === page &&
            !root.isFinishing && !root.isDestroyed && !page.isFinishing && !page.isDestroyed
    }
    private fun valid(lease: RequestLease): Boolean {
        val page = lease.page.get() ?: return false
        return AuthorPreviewPolicy.canUsePage(lease.session, current?.session, lease.author, current?.author,
            page, foreground.get(), eligible(page))
    }
    private fun clearSession() {
        current = null; owner.clear(); foreground.clear(); pages.clear(); worksTicket = null; calls.clear(); bodies.clear()
    }
}

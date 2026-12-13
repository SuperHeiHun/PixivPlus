package com.heihun.pixivplus.feature.filter

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.i18n.WorkText as W
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.net.FilterWork
import com.heihun.pixivplus.core.net.PayloadProcessor
import com.heihun.pixivplus.core.util.DetailPagerResolver
import com.heihun.pixivplus.core.util.ReflectUtil
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.WeakHashMap

/** 所有 UI 状态仅在主线程维护；不更改详情分页的数据或网络过滤白名单。 */
internal object DetailFilterController {
    private const val EXTRA = "pixivplus_detail_filter_return"
    private val details = setOf("jp.pxv.android.feature.illustviewer.detail.IllustDetailSingleActivity",
        "jp.pxv.android.feature.illustviewer.detail.IllustDetailPagerActivity")
    private val main = Handler(Looper.getMainLooper())
    private var installed = false
    private var lastSignature: Signature? = null
    private data class Signature(val keywords: List<String>, val tags: List<String>, val authors: List<String>, val sensitive: Boolean)
    private fun signature() = PayloadProcessor.rules.let { Signature(it.keywords, it.tags, it.authors, it.caseSensitive) }
    private class Session(val source: WeakReference<Activity>, val anchor: DetailListReturn.Anchor?,
        val entry: Signature, val permit: AuthorPreview.PagePermit?) {
        var detail = WeakReference<Activity>(null)
        var finished = false
    }
    private data class Ticket(val session: Session, val time: Long)
    private class Page(val activity: WeakReference<Activity>, var work: FilterWork,
        val toolbar: WeakReference<View>) {
        var mask = WeakReference<View>(null)
        var layout: View.OnLayoutChangeListener? = null
        val accessibility = WeakHashMap<View, Int>()
    }
    private val pending = LinkedHashMap<String, Ticket>()
    private val sessions = ArrayList<Session>()
    private val detailSessions = WeakHashMap<Activity, Session>()
    private val pages = WeakHashMap<ViewGroup, Page>()

    fun install(host: Host) {
        if (installed || host.versionName != "6.192.1") return
        val application = host.application ?: return
        val fragment = ReflectUtil.loadClass(host.classLoader, "a44") ?: return
        val navigator = ReflectUtil.loadClass(host.classLoader, "c44") ?: return
        val create = ReflectUtil.findMethod(fragment, "onCreateView", android.view.LayoutInflater::class.java,
            ViewGroup::class.java, Bundle::class.java) ?: return
        val destroy = ReflectUtil.findMethod(fragment, "onDestroyView") ?: return
        // 该导航器保留原列表对象，能精确关联列表，而不是从相似作品猜测来源。
        for (method in navigator.declaredMethods.filter { it.returnType == Intent::class.java && it.name in setOf("a", "b") }) {
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) = guarded {
                    val intent = param.result as? Intent ?: return@guarded
                    val source = DetailPagerResolver.activityOf(param.args.firstOrNull() as? android.content.Context) ?: return@guarded
                    val list = param.args.getOrNull(1) as? List<*>
                    val id = param.args.getOrNull(1) as? Long
                    prepare(source, intent, list, id)
                }
            })
        }
        // 单作品／非导航器入口仍可遮罩；无法精确识别列表则不强制刷新。
        for (method in Activity::class.java.declaredMethods.filter {
            it.name in setOf("startActivity", "startActivityForResult") && it.parameterTypes.firstOrNull() == Intent::class.java
        }) {
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) = guarded {
                    val source = param.thisObject as? Activity ?: return@guarded
                    val intent = param.args.firstOrNull() as? Intent ?: return@guarded
                    if (!intent.hasExtra(EXTRA)) prepare(source, intent, null, intent.getLongExtra("ILLUST_ID", -1).takeIf { it > 0 })
                }
                override fun afterHookedMethod(param: MethodHookParam) = guarded {
                    if (param.hasThrowable()) {
                        val intent = param.args.firstOrNull() as? Intent ?: return@guarded
                        pending.remove(intent.getStringExtra(EXTRA))
                        intent.removeExtra(EXTRA)
                    }
                }
            })
        }
        XposedBridge.hookMethod(create, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) = guarded {
                val root = param.result as? ViewGroup ?: return@guarded
                val activity = call(param.thisObject, "getActivity") as? Activity ?: return@guarded
                if (activity.javaClass.name !in details) return@guarded
                val work = FilterEntityReader.work(ReflectUtil.readField(param.thisObject, "L")) ?: return@guarded
                val toolbar = ReflectUtil.readField(ReflectUtil.readField(param.thisObject, "I"), "o") as? View
                pages[root] = Page(WeakReference(activity), work, WeakReference(toolbar))
                update(root, pages[root]!!)
            }
        })
        XposedBridge.hookMethod(destroy, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) = guarded {
                val root = call(param.thisObject, "getView") as? ViewGroup ?: return@guarded
                pages.remove(root)?.let { clearMask(root, it) }
            }
        })
        // 详情网络更新后的完整标签、译名与简介可能比初始列表实体更齐全。
        val caption = ReflectUtil.loadClass(host.classLoader,
            "jp.pxv.android.feature.component.androidview.DetailCaptionAndTagsView")
        caption?.declaredMethods?.filter { it.name == "setIllust" && it.parameterCount == 1 }?.forEach { method ->
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) = guarded {
                    val view = param.thisObject as? View ?: return@guarded
                    val work = FilterEntityReader.work(param.args.firstOrNull()) ?: return@guarded
                    var parent = view.parent
                    while (parent is View) {
                        val page = pages[parent]
                        if (parent is ViewGroup && page != null && page.work.id == work.id) {
                            page.work = work
                            update(parent, page)
                            break
                        }
                        parent = parent.parent
                    }
                }
            })
        }
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, state: Bundle?) = guarded {
                if (activity.javaClass.name !in details) return@guarded
                val nonce = activity.intent.getStringExtra(EXTRA)
                activity.intent.removeExtra(EXTRA)
                val ticket = pending.remove(nonce)
                val session = ticket?.takeIf { SystemClock.elapsedRealtime() - it.time in 0L..10000L }?.session
                    ?: return@guarded
                session.detail = WeakReference(activity)
                sessions.add(session)
                detailSessions[activity] = session
                refreshMasks()
            }
            override fun onActivityResumed(activity: Activity) = guarded {
                refreshMasks()
                val returning = sessions.filter { it.source.get() === activity &&
                    (it.finished || it.detail.get()?.isFinishing == true) }
                sessions.removeAll(returning.toSet())
                returning.forEach { session ->
                    if (signature() != session.entry) {
                        val anchor = session.anchor
                        if (anchor != null) DetailListReturn.refresh(activity, anchor, PayloadProcessor.rules,
                            AuthorPreview.pagePermit(activity)?.author)
                        else ModuleLog.i("DetailFilter", "return source list not adapted; no forced reload")
                    }
                }
            }
            override fun onActivityDestroyed(activity: Activity) = guarded {
                detailSessions.remove(activity)?.finished = true
                pages.entries.filter { it.value.activity.get() === activity }.forEach { (root, page) ->
                    clearMask(root, page); pages.remove(root)
                }
                sessions.removeAll { it.source.get() == null || it.source.get() === activity }
            }
            override fun onActivityPaused(activity: Activity) { }
            override fun onActivityStarted(activity: Activity) { }
            override fun onActivityStopped(activity: Activity) { }
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) { }
        })
        installed = true
        lastSignature = signature()
        ModuleLog.i("DetailFilter", "per-page mask and scoped list return hooks installed")
    }

    fun rulesChanged(force: Boolean = false) {
        if (!installed) return
        val refresh = {
            guarded {
                val next = signature()
                if (force || next != lastSignature) {
                    lastSignature = next
                    refreshMasks()
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) refresh() else main.post { refresh() }
    }

    private fun prepare(source: Activity, intent: Intent, list: List<*>?, id: Long?) {
        if (intent.component?.packageName != Host.PACKAGE || intent.component?.className !in details ||
            intent.selector != null || source.isFinishing || source.isDestroyed || source.javaClass.name in details) return
        val now = SystemClock.elapsedRealtime()
        pending.entries.removeAll { now - it.value.time > 10000L }
        while (pending.size >= 16) pending.remove(pending.keys.first())
        val anchor = DetailListReturn.capture(source, list, id)
        val session = Session(WeakReference(source), anchor, signature(), AuthorPreview.pagePermit(source))
        val nonce = UUID.randomUUID().toString()
        pending[nonce] = Ticket(session, now)
        intent.putExtra(EXTRA, nonce)
    }

    private fun refreshMasks() {
        pages.entries.toList().forEach { (root, page) -> update(root, page) }
    }
    private fun update(root: ViewGroup, page: Page) {
        val activity = page.activity.get() ?: return
        if (activity.isDestroyed || activity.isFinishing) { clearMask(root, page); return }
        val session = detailSessions[activity]
        val source = session?.source?.get()
        val permit = session?.permit
        // 新增作者屏蔽规则时，不让进入时的预览豁免压过用户的屏蔽操作。
        val preview = permit?.takeIf { source != null && session?.entry?.authors == signature().authors &&
            AuthorPreview.retainsPermit(source, it) }?.author
        if (!page.work.matches(PayloadProcessor.rules, preview)) { clearMask(root, page); return }
        (page.mask.get() as? FrameLayout)?.let {
            (it.getChildAt(0) as? TextView)?.text = W.FILTERED_WORK()
            return
        }
        val toolbar = page.toolbar.get()
        val mask = FrameLayout(root.context).apply {
            setBackgroundColor(Color.rgb(24, 24, 24))
            isClickable = true // 阻止操作底层作品；父 ViewPager 仍可拦截横向手势。
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            addView(TextView(context).apply {
                text = W.FILTERED_WORK()
                setTextColor(Color.WHITE)
                textSize = 18f
                gravity = Gravity.CENTER
                setPadding(24, 24, 24, 24)
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        page.mask = WeakReference(mask)
        mask.elevation = (0 until root.childCount).maxOfOrNull { root.getChildAt(it).elevation }?.plus(1f) ?: 1f
        root.addView(mask, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // 为返回／菜单工具栏留出顶部区域；不遮住整个 Activity 的导航。
        positionMask(root, page)
        page.layout = View.OnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
            if (view is ViewGroup) positionMask(view, page)
        }.also { root.addOnLayoutChangeListener(it) }
        for (index in 0 until root.childCount) {
            val child = root.getChildAt(index)
            if (child === mask || child === toolbar || contains(child, toolbar)) continue
            page.accessibility[child] = child.importantForAccessibility
            child.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        mask.bringToFront()
    }
    private fun clearMask(root: ViewGroup, page: Page) {
        page.layout?.let { root.removeOnLayoutChangeListener(it) }
        page.layout = null
        page.mask.get()?.let { root.removeView(it) }
        page.mask.clear()
        page.accessibility.forEach { (view, original) -> view.importantForAccessibility = original }
        page.accessibility.clear()
    }
    private fun positionMask(root: ViewGroup, page: Page) {
        val mask = page.mask.get() ?: return
        val toolbar = page.toolbar.get() ?: return
        val params = mask.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val rootAt = IntArray(2); val barAt = IntArray(2)
        root.getLocationInWindow(rootAt); toolbar.getLocationInWindow(barAt)
        val margin = (barAt[1] - rootAt[1] + toolbar.height).coerceAtLeast(
            (56 * root.resources.displayMetrics.density).toInt())
        if (params.topMargin != margin) { params.topMargin = margin; mask.layoutParams = params }
    }
    private fun contains(view: View, target: View?): Boolean {
        if (target == null) return false
        var parent: android.view.ViewParent? = target.parent
        while (parent != null) { if (parent === view) return true; parent = parent.parent }
        return false
    }
    private fun call(value: Any, name: String) = ReflectUtil.invoke(value, ReflectUtil.findMethod(value.javaClass, name))
    private inline fun guarded(action: () -> Unit) {
        if (Looper.myLooper() != Looper.getMainLooper()) return
        try { action() } catch (t: Throwable) { ModuleLog.w("DetailFilter", "UI hook failed", t) }
    }
}

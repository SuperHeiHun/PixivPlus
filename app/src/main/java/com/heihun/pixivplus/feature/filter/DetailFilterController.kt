package com.heihun.pixivplus.feature.filter

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.ColorDrawable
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
import com.heihun.pixivplus.core.net.DetailFilterPolicy
import com.heihun.pixivplus.core.net.PayloadProcessor
import com.heihun.pixivplus.core.util.DetailPagerResolver
import com.heihun.pixivplus.core.util.ReflectUtil
import de.robv.android.xposed.XC_MethodHook
import com.heihun.pixivplus.feature.DiagnosticHookBridge as XposedBridge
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
    private var contract: FilterHostContract? = null
    private var lastSignature: Signature? = null
    private data class Signature(
        val keywords: List<String>, val tags: List<String>, val authors: List<String>, val sensitive: Boolean,
        val minimumViews: Long, val minimumBookmarks: Long, val metricsSearchOnly: Boolean
    )
    private fun signature() = PayloadProcessor.rules.let {
        Signature(it.keywords, it.tags, it.authors, it.caseSensitive, it.minimumViews, it.minimumBookmarks, it.metricsSearchOnly)
    }
    private class Session(val source: WeakReference<Activity>, val anchor: DetailListReturn.Anchor?,
        val entry: Signature, val permit: AuthorPreview.PagePermit?) {
        var detail = WeakReference<Activity>(null)
        var finished = false
    }
    private data class Ticket(val session: Session, val time: Long)
    private class Page(val activity: WeakReference<Activity>, var work: FilterWork,
        val toolbar: WeakReference<View>) {
        var mask = WeakReference<View>(null)
        var toolbarBackground: Drawable? = null
        var toolbarElevation = 0f
        var toolbarTranslationZ = 0f
        var toolbarChanged = false
        val accessibility = WeakHashMap<View, Int>()
    }
    private class PagerState {
        var selected: Int? = null
        var direction = 1
        var switching = false
        var redirect: Int? = null
        var generation = 0L
        var queued = false
    }
    private val pending = LinkedHashMap<String, Ticket>()
    private val sessions = ArrayList<Session>()
    private val detailSessions = WeakHashMap<Activity, Session>()
    private val pages = WeakHashMap<ViewGroup, Page>()
    private val pagers = WeakHashMap<Activity, PagerState>()
    private var foreground = WeakReference<Activity>(null)

    fun install(host: Host) {
        if (installed) return
        val profile = FilterHostContract.forHost(host.versionName, host.versionCode) ?: return
        val application = host.application ?: return
        val fragment = ReflectUtil.loadClass(host.classLoader, profile.fragment) ?: return
        val navigator = ReflectUtil.loadClass(host.classLoader, profile.navigator) ?: return
        val create = ReflectUtil.findMethod(fragment, "onCreateView", android.view.LayoutInflater::class.java,
            ViewGroup::class.java, Bundle::class.java) ?: return
        val destroy = ReflectUtil.findMethod(fragment, "onDestroyView") ?: return
        val base = ReflectUtil.loadClass(host.classLoader, profile.detailBase) ?: return
        val selected = ReflectUtil.findMethod(base, "onPageSelected", Int::class.javaPrimitiveType!!) ?: return
        if (ReflectUtil.findField(fragment, profile.illustField)?.type?.name != profile.illustClass) return
        val binding = ReflectUtil.findField(fragment, "I")?.type ?: return
        if (ReflectUtil.findField(binding, profile.toolbarField) == null) return
        val caption = ReflectUtil.loadClass(host.classLoader,
            "jp.pxv.android.feature.component.androidview.DetailCaptionAndTagsView") ?: return
        val captionUpdate = caption.declaredMethods.singleOrNull { it.name == profile.captionMethod &&
            it.parameterTypes.map { type -> type.name } == profile.captionParameters } ?: return
        val navigations = navigator.declaredMethods.filter { it.returnType == Intent::class.java &&
            ((it.name == "a" && it.parameterTypes.map { type -> type.name } == profile.navigatorParameters) ||
                (it.name == "b" && it.parameterTypes.map { type -> type.name } == listOf("android.content.Context",
                    "long", "jp.pxv.android.domain.commonentity.BrowsingHistoryScreen"))) }
        if (navigations.size != 2) return
        contract = profile
        XposedBridge.hookMethod(selected, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) = guarded {
                val activity = param.thisObject as? Activity ?: return@guarded
                val index = param.args.firstOrNull() as? Int ?: return@guarded
                val state = pagers.getOrPut(activity) { PagerState() }
                val previous = state.selected
                state.selected = index
                state.generation++
                state.queued = false
                if (state.redirect == index) {
                    state.redirect = null
                    return@guarded // 模块定位不当作一次反向滑动，避免边界跳回时来回循环。
                }
                state.redirect = null
                if (previous == null || previous == index) return@guarded
                state.direction = if (index > previous) 1 else -1
                state.switching = true
                skipBlocked(activity, state)
            }
        })
        // 该导航器保留原列表对象，能精确关联列表，而不是从相似作品猜测来源。
        for (method in navigations) {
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
        // 单作品/非导航器入口仍可遮罩；无法精确识别列表则不强制刷新。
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
                val work = FilterEntityReader.work(ReflectUtil.readField(param.thisObject, profile.illustField)) ?: return@guarded
                val toolbar = ReflectUtil.readField(ReflectUtil.readField(param.thisObject, "I"), profile.toolbarField) as? View
                pages[root] = Page(WeakReference(activity), work, WeakReference(toolbar))
                update(root, pages[root]!!)
            }
        })
        XposedBridge.hookMethod(destroy, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) = guarded {
                val root = call(param.thisObject, "getView") as? ViewGroup ?: return@guarded
                pages.remove(root)?.let { clearMask(it) }
            }
        })
        // 详情网络更新后的完整标签、译名与简介可能比初始列表实体更齐全。
        XposedBridge.hookMethod(captionUpdate, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) = guarded {
                val view = param.thisObject as? View ?: return@guarded
                val work = FilterEntityReader.work(param.args.firstOrNull()) ?: return@guarded
                var parent = view.parent
                while (parent is View) {
                    val page = pages[parent]
                    if (parent is ViewGroup && page != null && page.work.id == work.id) {
                        page.work = work
                        update(parent, page)
                        page.activity.get()?.let { activity -> pagers[activity]?.takeIf { it.switching }
                            ?.let { skipBlocked(activity, it) } }
                        break
                    }
                    parent = parent.parent
                }
            }
        })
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
                foreground = WeakReference(activity)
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
                pagers.remove(activity)
                if (foreground.get() === activity) foreground.clear()
                pages.entries.filter { it.value.activity.get() === activity }.forEach { (root, page) ->
                    clearMask(page); pages.remove(root)
                }
                sessions.removeAll { it.source.get() == null || it.source.get() === activity }
            }
            override fun onActivityPaused(activity: Activity) = guarded {
                if (foreground.get() === activity) foreground.clear()
                pagers[activity]?.let { it.generation++; it.queued = false }
            }
            override fun onActivityStarted(activity: Activity) { }
            override fun onActivityStopped(activity: Activity) { }
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) { }
        })
        installed = true
        lastSignature = signature()
        ModuleLog.i("DetailFilter", "${host.versionName} per-page mask and scoped list return hooks installed")
    }

    fun rulesChanged(force: Boolean = false) {
        if (!installed) return
        val refresh = {
            guarded {
                val next = signature()
                if (force || next != lastSignature) {
                    if (next != lastSignature) pagers.values.forEach {
                        it.generation++; it.queued = false; it.switching = false
                    }
                    lastSignature = next
                    refreshMasks()
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) refresh() else main.post { refresh() }
    }

    /** 列表快捷屏蔽确认后更新触发该操作的精确列表，避免只修改规则但保留旧卡片。 */
    fun authorBlockedInList(activity: Activity, entity: Any) = guarded {
        if (activity.javaClass.name in details || activity.isFinishing || activity.isDestroyed) return@guarded
        val anchor = DetailListReturn.capture(activity, null, null, entity)
        if (anchor == null) {
            ModuleLog.i("DetailFilter", "quick-block source list not adapted; no forced reload")
            return@guarded
        }
        // 配置通知已重载规则；延后到确认弹窗结束，仍校验原列表/布局实例。
        activity.window.decorView.post {
            guarded { DetailListReturn.refresh(activity, anchor, PayloadProcessor.rules,
                AuthorPreview.pagePermit(activity)?.author) }
        }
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
        if (activity.isDestroyed || activity.isFinishing) { clearMask(page); return }
        if (!page.work.matches(PayloadProcessor.rules, previewAuthor(activity))) { clearMask(page); return }
        (page.mask.get() as? FrameLayout)?.let {
            (it.getChildAt(0) as? TextView)?.text = W.FILTERED_WORK()
            return
        }
        val toolbar = page.toolbar.get()
        // 工具栏位于全屏 CoordinatorLayout 内。遮罩与工具栏同父级，覆盖到顶部；
        // 工具栏本身改为不透明并置于遮罩之上，不再为透明工具栏留出漏图区域。
        val container = toolbar?.parent as? ViewGroup ?: root
        val mask = FrameLayout(container.context).apply {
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
        mask.elevation = (0 until container.childCount).maxOfOrNull { container.getChildAt(it).elevation +
            container.getChildAt(it).translationZ }?.plus(1f) ?: 1f
        container.addView(mask, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (toolbar != null) {
            page.toolbarBackground = toolbar.background
            page.toolbarElevation = toolbar.elevation
            page.toolbarTranslationZ = toolbar.translationZ
            page.toolbarChanged = true
            toolbar.background = ColorDrawable(Color.rgb(24, 24, 24)) // 不修改原共享背景 Drawable。
            toolbar.elevation = mask.elevation + 1f
            toolbar.translationZ = mask.elevation + 1f
        }
        for (index in 0 until container.childCount) {
            val child = container.getChildAt(index)
            if (child === mask || child === toolbar || contains(child, toolbar)) continue
            page.accessibility[child] = child.importantForAccessibility
            child.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        mask.bringToFront()
        toolbar?.bringToFront()
    }
    private fun clearMask(page: Page) {
        page.mask.get()?.let { (it.parent as? ViewGroup)?.removeView(it) }
        page.mask.clear()
        if (page.toolbarChanged) {
            page.toolbar.get()?.let {
                it.background = page.toolbarBackground
                it.elevation = page.toolbarElevation
                it.translationZ = page.toolbarTranslationZ
            }
            page.toolbarBackground = null
            page.toolbarChanged = false
        }
        page.accessibility.forEach { (view, original) -> view.importantForAccessibility = original }
        page.accessibility.clear()
    }
    private fun previewAuthor(activity: Activity): Long? {
        val session = detailSessions[activity] ?: return null
        val source = session.source.get() ?: return null
        val permit = session.permit ?: return null
        return permit.takeIf { session.entry.authors == signature().authors && AuthorPreview.retainsPermit(source, it) }?.author
    }
    private fun skipBlocked(activity: Activity, state: PagerState) {
        if (state.queued || !state.switching || activity.isFinishing || activity.isDestroyed) return
        val index = DetailPagerResolver.currentIndex(activity) ?: return
        if (state.selected != index) return
        val work = DetailPagerResolver.itemAt(activity, index)?.let { FilterEntityReader.work(it) } ?: return
        if (!blocked(activity, work)) return
        val pager = ReflectUtil.readField(ReflectUtil.readField(activity, "E"), contract?.pagerField ?: return) as? View ?: return
        val generation = state.generation
        val id = work.id
        state.queued = true
        // 离开 onPageSelected 的宿主回调栈后定位，不删分页项，不平滑播放中间命中项。
        pager.post {
            guarded {
                if (pagers[activity] !== state || state.generation != generation) return@guarded
                state.queued = false
                if (foreground.get() !== activity || activity.isFinishing || activity.isDestroyed ||
                    DetailPagerResolver.currentIndex(activity) != index || DetailPagerResolver.currentIllustId(activity) != id) return@guarded
                val adapter = ReflectUtil.readField(activity, "D") ?: return@guarded
                val count = call(adapter, "getCount") as? Int ?: return@guarded
                val target = DetailFilterPolicy.nextVisible(count, index, state.direction) { candidate ->
                    val item = FilterEntityReader.work(DetailPagerResolver.itemAt(activity, candidate))
                    item != null && blocked(activity, item)
                } ?: return@guarded
                val method = ReflectUtil.findMethod(pager.javaClass, "setCurrentItem", Int::class.javaPrimitiveType!!,
                    Boolean::class.javaPrimitiveType!!) ?: return@guarded
                state.redirect = target
                ReflectUtil.invoke(pager, method, target, false)
                if (DetailPagerResolver.currentIndex(activity) != target) state.redirect = null
            }
        }
    }
    private fun blocked(activity: Activity, work: FilterWork): Boolean {
        val complete = pages.values.firstOrNull { it.activity.get() === activity && it.work.id == work.id }?.work ?: work
        return complete.matches(PayloadProcessor.rules, previewAuthor(activity))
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

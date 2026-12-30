package com.heihun.pixivplus.feature.blockmenu

import android.app.Activity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.WorkContext
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.config.RuleAppender
import com.heihun.pixivplus.core.i18n.CommonText as C
import com.heihun.pixivplus.core.i18n.WorkText as W
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.util.CurrentWorkHook
import com.heihun.pixivplus.core.util.DetailPagerResolver
import com.heihun.pixivplus.core.util.EntityReader
import com.heihun.pixivplus.core.util.FeatureMenuOrder
import com.heihun.pixivplus.core.util.MenuHooks
import com.heihun.pixivplus.core.util.ReflectUtil
import com.heihun.pixivplus.core.util.WorkPopupHooks
import com.heihun.pixivplus.core.util.DetailContentHostContract
import com.heihun.pixivplus.core.util.DetailContentResolver
import com.heihun.pixivplus.core.util.ForegroundActivityTracker
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.feature.ConfigurableFeature
import com.heihun.pixivplus.ui.panel.ConfirmDialog
import com.heihun.pixivplus.ui.panel.TagSelectDialog
import de.robv.android.xposed.XC_MethodHook
import com.heihun.pixivplus.feature.DiagnosticHookBridge as XposedBridge
import java.lang.reflect.Method
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

class DetailMenuFeature : ConfigurableFeature("blockmenu", "详情页快捷屏蔽", ConfigKeys.FILTER_ENABLED) {

    private val hookedMethods = Collections.newSetFromMap(ConcurrentHashMap<Method, Boolean>())

    private companion object {
        const val ID_BLOCK_BY_TAG = 0x00f10001
        const val ID_BLOCK_AUTHOR = 0x00f10002
        const val ID_BLOCK_TITLE = 0x00f10003
        const val POLL_INTERVAL_MS = 700L
        const val CAPTURE_FALLBACK_MS = 5000L
        const val TOOLBAR_CLASS = "com.google.android.material.appbar.MaterialToolbar"
        const val DETAIL_TAGS_VIEW_CLASS =
            "jp.pxv.android.feature.component.androidview.DetailCaptionAndTagsView"
        val NO_ACCESSOR = Any()
    }

    @Volatile
    private var viewCaptureReported = false

    @Volatile
    private var menuReady = false

    @Volatile
    private var lastCaptionCaptureAt = 0L

    private val menuAccessorCache = ConcurrentHashMap<Class<*>, Any>()

    private val menuFlagCache = ConcurrentHashMap<Class<*>, Boolean>()

    private val detailActivities = listOf(
        "jp.pxv.android.feature.illustviewer.detail.IllustDetailSingleActivity",
        "jp.pxv.android.feature.illustviewer.detail.IllustDetailPagerActivity",
        "jp.pxv.android.feature.novelviewer.noveltext.NovelTextActivity"
    )

    @Volatile
    private var currentActivity: Activity? = null

    private val detailDepth = java.util.concurrent.atomic.AtomicInteger(0)
    private var contract: DetailContentHostContract? = null

    override fun onLanguageChanged(host: Host) { refreshMenuItems() }
    override fun onConfigChanged(host: Host) { refreshMenuItems() }

    override fun hook(host: Host) {
        val mapping = DetailContentHostContract.forHost(host.versionName, host.versionCode) ?: return
        if (!mapping.verify(host.classLoader)) {
            ModuleLog.w(displayName, "quick-block content contract unavailable")
            return
        }
        contract = mapping
        ForegroundActivityTracker.install(host.application)
        WorkPopupHooks.register(host, { W.MUTE_CREATOR() }, { isEnabled(ConfigStoreRegistry.store) }) { activity, entity ->
            val snapshot = com.heihun.pixivplus.core.WorkSnapshot(
                id = (ReflectUtil.invoke(entity, ReflectUtil.findMethod(entity.javaClass, "getId")) as? Long) ?: 0L,
                type = EntityReader.type(entity, "ILLUST"),
                title = EntityReader.title(entity),
                authorId = EntityReader.authorId(entity),
                authorName = EntityReader.authorName(entity),
                authorAccount = EntityReader.authorAccount(entity),
                tags = EntityReader.tags(entity)
            )
            blockAuthor(activity, snapshot, entity)
        }
        hookToolbarListener(host)
        hookCaptionView(host)
        hookPageChange(host)
        for (className in detailActivities) {
            hookActivityLifecycle(host, className)
        }
        ModuleLog.i(displayName, "${host.versionName} scoped detail quick-block hooks installed")
        com.heihun.pixivplus.feature.HookDiagnostics.installed()
    }

    private fun hookPageChange(host: Host) {
        val base = contract?.profile?.detailBase ?: return
        val clazz = listOf(base, "defpackage.$base")
            .asSequence()
            .mapNotNull { ReflectUtil.loadClass(host.classLoader, it) }
            .firstOrNull()
        if (clazz == null) {
            ModuleLog.w(displayName, "detail base activity class not found for page hook")
            return
        }
        val method = ReflectUtil.findMethod(
            clazz,
            "onPageSelected",
            Int::class.javaPrimitiveType ?: return
        ) ?: return
        if (!hookedMethods.add(method)) return
        try {
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = currentActivity ?: return
                    if (param.hasThrowable() || param.thisObject !== activity) return
                    val decor = activity.window?.decorView ?: return
                    decor.postDelayed({ refreshMenuItems() }, 200L)
                    decor.postDelayed({ refreshMenuItems() }, 700L)
                }
            })
            ModuleLog.i(displayName, "detail page change hook installed")
        } catch (t: Throwable) {
            ModuleLog.w(displayName, "detail page change hook failed", t)
        }
    }

    private fun hookCaptionView(host: Host) {
        val installed = CurrentWorkHook.install(host, displayName) { entity, id, defaultType ->
            lastCaptionCaptureAt = System.currentTimeMillis()
            capture(entity, id, defaultType)
            refreshMenuItems()
        }
        ModuleLog.i(displayName, "caption view hooks installed: $installed")
    }

    private fun capture(entity: Any, id: Long, defaultType: String) {
        try {
            val work = com.heihun.pixivplus.core.net.PayloadProcessor.lookupWork(id)
            val entityTags = EntityReader.tags(entity)
            val snapshot = com.heihun.pixivplus.core.WorkSnapshot(
                id = id,
                type = EntityReader.type(entity, defaultType),
                title = EntityReader.title(entity) ?: work?.title,
                authorId = EntityReader.authorId(entity) ?: work?.authorId,
                authorName = EntityReader.authorName(entity) ?: work?.authorName,
                authorAccount = EntityReader.authorAccount(entity),
                tags = entityTags.ifEmpty { work?.tags.orEmpty() }
            )
            WorkContext.update(snapshot)
            if (entityTags.isNotEmpty()) {
                ModuleLog.d(
                    displayName,
                    "captured work id=$id type=${snapshot.type} tags=${entityTags.size} title=${snapshot.title}"
                )
            }
        } catch (t: Throwable) {
            ModuleLog.w(displayName, "capture failed", t)
        }
    }

    private fun resolveSnapshot(): com.heihun.pixivplus.core.WorkSnapshot? {
        val activity = currentActivity
        if (activity != null) {
            try {
                val entity = DetailContentResolver.currentEntity(activity) ?: return null
                    val idMethod = ReflectUtil.findMethod(entity.javaClass, "getId")
                    val id = ReflectUtil.invoke(entity, idMethod) as? Long
                    if (id != null) {
                        val tags = EntityReader.tags(entity)
                        ModuleLog.d(
                            displayName,
                            "resolve from pager id=$id tags=${tags.size} title=${EntityReader.title(entity)}"
                        )
                        capture(entity, id, if (activity.javaClass.name.endsWith("NovelTextActivity")) "NOVEL" else "ILLUST")
                    }
            } catch (t: Throwable) {
                ModuleLog.w(displayName, "resolve current work failed", t)
            }
        }
        val id = activity?.let(DetailContentResolver::target)?.id ?: return null
        return WorkContext.current?.takeIf { it.id == id }
    }

    private fun refreshMenuItems() {
        val activity = currentActivity ?: return
        try {
            var restored = 0
            for (toolbar in findToolbars(activity.window?.decorView ?: return)) {
                val menu = readMenu(toolbar) ?: continue
                if (addMenuItems(menu, toolbar)) restored++
            }
            if (restored > 0) {
                ModuleLog.i(displayName, "quick-block menu items restored on $restored toolbar(s)")
            }
        } catch (t: Throwable) {
            ModuleLog.w(displayName, "refresh menu items failed", t)
        }
    }

    private fun hookToolbarListener(host: Host) {
        val toolbarClass = ReflectUtil.loadClass(host.classLoader, TOOLBAR_CLASS)
        if (toolbarClass == null) {
            ModuleLog.w(displayName, "toolbar class not found")
            return
        }
        val setter = toolbarClass.methods.firstOrNull { method ->
            method.name == "setOnMenuItemClickListener" && method.parameterCount == 1
        }
        if (setter == null) {
            ModuleLog.w(displayName, "setOnMenuItemClickListener not found")
            return
        }
        if (!hookedMethods.add(setter)) return
        try {
            XposedBridge.hookMethod(setter, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val listener = param.args?.firstOrNull() ?: return
                    hookListenerClick(listener.javaClass)
                }
            })
            ModuleLog.i(displayName, "toolbar listener hook installed")
        } catch (t: Throwable) {
            ModuleLog.w(displayName, "toolbar listener hook failed", t)
        }
    }

    private fun hookListenerClick(listenerClass: Class<*>) {
        val method = listenerClass.methods.firstOrNull { candidate ->
            candidate.parameterCount == 1 && candidate.parameterTypes[0] == MenuItem::class.java &&
                (candidate.returnType == Boolean::class.javaPrimitiveType || candidate.returnType == Void.TYPE)
        } ?: return
        if (!hookedMethods.add(method)) return
        try {
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val item = param.args?.firstOrNull() as? MenuItem ?: return
                    val activity = currentActivity ?: return
                    if (!ForegroundActivityTracker.isResumed(activity) || !isEnabled(ConfigStoreRegistry.store)) return
                    if (item.itemId == ID_BLOCK_BY_TAG || item.itemId == ID_BLOCK_AUTHOR || item.itemId == ID_BLOCK_TITLE) {
                        val snapshot = resolveSnapshot()
                        ModuleLog.i(
                            displayName,
                            "quick-block item clicked id=${item.itemId} work=${snapshot?.id} " +
                                "title=${snapshot?.title} author=${snapshot?.authorName} tags=${snapshot?.tags?.size}"
                        )
                    }
                    when (item.itemId) {
                        ID_BLOCK_BY_TAG -> {
                            showTagDialog()
                            param.result = true
                        }
                        ID_BLOCK_AUTHOR -> {
                            blockAuthor()
                            param.result = true
                        }
                        ID_BLOCK_TITLE -> {
                            blockTitle()
                            param.result = true
                        }
                    }
                }
            })
            ModuleLog.i(displayName, "menu click hook installed on ${listenerClass.name}.${method.name}")
        } catch (t: Throwable) {
            ModuleLog.w(displayName, "menu click hook failed", t)
        }
    }

    private fun hookActivityLifecycle(host: Host, className: String) {
        val clazz = ReflectUtil.loadClass(host.classLoader, className) ?: return
        val onResume = ReflectUtil.findMethod(clazz, "onResume") ?: return
        if (hookedMethods.add(onResume)) {
            XposedBridge.hookMethod(onResume, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    if (!isDetailActivity(activity)) return
                    detailDepth.incrementAndGet()
                    startPolling(activity)
                }
            })
        }
        val onPause = ReflectUtil.findMethod(clazz, "onPause")
        if (onPause != null && hookedMethods.add(onPause)) {
            XposedBridge.hookMethod(onPause, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    if (!isDetailActivity(activity)) return
                    activity.window?.decorView?.removeCallbacks(pollTask)
                    if (currentActivity === activity) currentActivity = null
                    val remaining = detailDepth.updateAndGet { value -> if (value > 0) value - 1 else 0 }
                    if (remaining == 0) WorkContext.clear()
                }
            })
        }
    }

    private val pollTask = object : Runnable {
        override fun run() {
            val activity = currentActivity ?: return
            try {
                injectInto(activity)
            } catch (_: Throwable) {
            }
            activity.window?.decorView?.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    private fun startPolling(activity: Activity) {
        currentActivity = activity
        menuReady = false
        activity.window?.decorView?.removeCallbacks(pollTask)
        activity.window?.decorView?.postDelayed(pollTask, 400L)
    }

    private fun isDetailActivity(activity: Activity): Boolean {
        return detailActivities.contains(activity.javaClass.name)
    }

    private fun injectInto(activity: Activity): Boolean {
        return try {
            captureFromViews(activity)
            var injected = 0
            for (toolbar in findToolbars(activity.window?.decorView ?: return false)) {
                val menu = readMenu(toolbar) ?: continue
                if (addMenuItems(menu, toolbar)) injected++
            }
            menuReady = injected > 0 || menuReady
            true
        } catch (t: Throwable) {
            ModuleLog.w(displayName, "menu injection failed", t)
            false
        }
    }

    private fun captureFromViews(activity: Activity) {
        try {
            if (System.currentTimeMillis() - lastCaptionCaptureAt < CAPTURE_FALLBACK_MS) return
            val root = activity.window?.decorView ?: return
            val holder = findDetailView(root)
            if (holder == null) {
                if (!viewCaptureReported) {
                    viewCaptureReported = true
                    ModuleLog.d(displayName, "caption view not in tree yet")
                }
                return
            }
            val entity = contract?.captionEntity(holder)
            if (entity == null) {
                if (!viewCaptureReported) {
                    viewCaptureReported = true
                    ModuleLog.d(displayName, "caption view entity field empty")
                }
                return
            }
            val idMethod = ReflectUtil.findMethod(entity.javaClass, "getId") ?: return
            val id = ReflectUtil.invoke(entity, idMethod) as? Long ?: return
            if (DetailContentResolver.target(activity)?.id != id) return
            capture(entity, id, if (activity.javaClass.name.endsWith("NovelTextActivity")) "NOVEL" else "ILLUST")
        } catch (_: Throwable) {
        }
    }

    private fun findDetailView(root: View): View? {
        if (root.javaClass.name == DETAIL_TAGS_VIEW_CLASS) return root
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) {
                val child = root.getChildAt(index) ?: continue
                val found = findDetailView(child) ?: continue
                return found
            }
        }
        return null
    }

    private fun findToolbars(root: View): List<View> {
        val result = ArrayList<View>()
        collectToolbars(root, result)
        return result
    }

    private fun collectToolbars(root: View, out: MutableList<View>) {
        if (hasMenuAccessor(root)) {
            out.add(root)
            return
        }
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) {
                val child = root.getChildAt(index) ?: continue
                collectToolbars(child, out)
            }
        }
    }

    private fun hasMenuAccessor(view: View): Boolean {
        return menuFlagCache.getOrPut(view.javaClass) {
            try {
                view.javaClass.methods.any { method ->
                    method.parameterCount == 0 && method.returnType == Menu::class.java
                }
            } catch (_: Throwable) {
                false
            }
        }
    }

    private fun readMenu(toolbar: View): Menu? {
        val cached = menuAccessorCache.getOrPut(toolbar.javaClass) {
            try {
                toolbar.javaClass.methods.firstOrNull { candidate ->
                    candidate.parameterCount == 0 && candidate.returnType == Menu::class.java
                } ?: NO_ACCESSOR
            } catch (_: Throwable) {
                NO_ACCESSOR
            }
        }
        if (cached === NO_ACCESSOR) return null
        return ReflectUtil.invoke(toolbar, cached as Method) as? Menu
    }

    private fun addMenuItems(menu: Menu, toolbar: View? = null): Boolean {
        var changed = MenuHooks.ensureItem(menu, ID_BLOCK_BY_TAG, FeatureMenuOrder.BLOCK_TAG, W.MUTE_BY_TAG())
        changed = MenuHooks.ensureItem(menu, ID_BLOCK_AUTHOR, FeatureMenuOrder.BLOCK_AUTHOR, W.MUTE_CURRENT_CREATOR()) || changed
        changed = MenuHooks.ensureItem(menu, ID_BLOCK_TITLE, FeatureMenuOrder.BLOCK_TITLE, W.MUTE_TITLE()) || changed
        for (id in listOf(ID_BLOCK_BY_TAG, ID_BLOCK_AUTHOR, ID_BLOCK_TITLE))
            menu.findItem(id)?.isVisible = isEnabled(ConfigStoreRegistry.store)
        if (changed) {
            val marker = toolbar?.let { "@${Integer.toHexString(System.identityHashCode(it))}" }.orEmpty()
            ModuleLog.i(displayName, "quick-block menu items added$marker (total=${menu.size()})")
        }
        return changed
    }

    private fun showTagDialog() {
        val activity = currentActivity
        val tags = resolveSnapshot()?.tags.orEmpty()
        ModuleLog.i(displayName, "showTagDialog activity=${activity != null} tags=${tags.size}")
        if (activity == null) {
            ModuleLog.w(displayName, "no activity for dialog")
            return
        }
        val target = DetailContentResolver.target(activity) ?: return
        if (!isEnabled(ConfigStoreRegistry.store) || !DetailContentResolver.isCurrent(activity, target)) return
        if (tags.isEmpty()) {
            toast(activity, W.NO_TAGS())
            return
        }
        try {
            TagSelectDialog.show(activity, tags) { selected ->
                if (!isEnabled(ConfigStoreRegistry.store) || !DetailContentResolver.isCurrent(activity, target)) return@show
                if (selected.isEmpty()) {
                    toast(activity, W.NO_SELECTED_TAGS())
                    return@show
                }
                val current = ConfigStoreRegistry.store.get(ConfigKeys.FILTER_TAGS)
                ConfigStoreRegistry.store.put(
                    ConfigKeys.FILTER_TAGS,
                    RuleAppender.append(current, selected)
                )
                toast(activity, W.TAGS_ADDED(selected.size))
                ModuleLog.i(displayName, "block-by-tag appended ${selected.size} tags: ${selected.joinToString(", ")}")
            }
        } catch (t: Throwable) {
            ModuleLog.w(displayName, "tag dialog failed", t)
        }
    }

    private fun blockAuthor(
        targetActivity: Activity? = currentActivity,
        snapshot: com.heihun.pixivplus.core.WorkSnapshot? = resolveSnapshot(),
        sourceEntity: Any? = null
    ) {
        val activity = targetActivity ?: return
        if (!isEnabled(ConfigStoreRegistry.store)) return
        val detailTarget = if (sourceEntity == null) DetailContentResolver.target(activity) else null
        fun valid(): Boolean = isEnabled(ConfigStoreRegistry.store) && !activity.isFinishing && !activity.isDestroyed &&
            ForegroundActivityTracker.isResumed(activity) && (if (sourceEntity != null)
                contract?.workId(sourceEntity) == snapshot?.id && snapshot?.id != null
            else detailTarget != null && detailTarget.id == snapshot?.id && DetailContentResolver.isCurrent(activity, detailTarget))
        if (!valid()) return
        val authorId = snapshot?.authorId?.takeIf { it > 0L }
        val fallbackName = snapshot?.authorName?.takeIf { it.isNotEmpty() }
            ?: snapshot?.authorAccount?.takeIf { it.isNotEmpty() }
        if (authorId == null && fallbackName.isNullOrEmpty()) {
            toast(activity, W.NO_CREATOR())
            return
        }
        // 优先 UID 精确规则；实体缺失时退回名称 / 账号（旧规则仍按名称匹配）。
        val rule = authorId?.toString() ?: fallbackName!!
        if (ruleExists(ConfigStoreRegistry.store.get(ConfigKeys.FILTER_AUTHORS), rule)) {
            sourceEntity?.let { com.heihun.pixivplus.feature.filter.DetailFilterController.authorBlockedInList(activity, it) }
            toast(activity, W.CREATOR_ALREADY_MUTED())
            return
        }
        val message = if (authorId != null) {
            W.MUTE_UID_NOTE(authorId, fallbackName ?: C.UNKNOWN())
        } else {
            W.MUTE_NAME_NOTE(fallbackName)
        }
        ConfirmDialog.show(activity, W.MUTE_CURRENT_CREATOR(), message, W.MUTE()) {
            if (!valid()) return@show
            if (authorId != null) {
                val info = snapshot?.let { com.heihun.pixivplus.core.net.PayloadProcessor.lookupWork(it.id) }
                com.heihun.pixivplus.core.db.AuthorProfiles.remember(
                    com.heihun.pixivplus.core.db.AuthorProfileDao.Profile(authorId, fallbackName,
                        snapshot?.authorAccount, info?.avatarUrl))
            }
            val current = ConfigStoreRegistry.store.get(ConfigKeys.FILTER_AUTHORS)
            ConfigStoreRegistry.store.put(ConfigKeys.FILTER_AUTHORS, RuleAppender.append(current, listOf(rule)))
            if (sourceEntity != null && com.heihun.pixivplus.core.net.FilterRules.parse(
                    ConfigStoreRegistry.store.get(ConfigKeys.FILTER_AUTHORS)).contains(rule)) {
                com.heihun.pixivplus.feature.filter.DetailFilterController.authorBlockedInList(activity, sourceEntity)
            }
            toast(activity, if (authorId != null) W.MUTED_UID(authorId) else W.MUTED_CREATOR(fallbackName))
            ModuleLog.i(displayName, "block-by-author appended rule=$rule")
        }
    }

    private fun blockTitle() {
        val activity = currentActivity ?: return
        val target = DetailContentResolver.target(activity) ?: return
        if (!isEnabled(ConfigStoreRegistry.store) || !DetailContentResolver.isCurrent(activity, target)) return
        val title = resolveSnapshot()?.title?.takeIf { it.isNotEmpty() }
        if (title.isNullOrEmpty()) {
            toast(activity, W.NO_TITLE())
            return
        }
        val current = ConfigStoreRegistry.store.get(ConfigKeys.FILTER_KEYWORDS)
        if (ruleExists(current, title)) {
            toast(activity, W.TITLE_ALREADY_MUTED())
            return
        }
        ConfirmDialog.show(
            activity,
            W.MUTE_TITLE(),
            W.MUTE_TITLE_NOTE(title),
            W.MUTE()
        ) {
            if (!isEnabled(ConfigStoreRegistry.store) || !DetailContentResolver.isCurrent(activity, target)) return@show
            val latest = ConfigStoreRegistry.store.get(ConfigKeys.FILTER_KEYWORDS)
            ConfigStoreRegistry.store.put(ConfigKeys.FILTER_KEYWORDS, RuleAppender.append(latest, listOf(title)))
            toast(activity, W.MUTED_TITLE(title))
            ModuleLog.i(displayName, "block-by-title appended title=$title")
        }
    }

    /** 规则是否已存在（逐行比对，忽略两侧引号，避免 RuleAppender 产生重复行）。 */
    private fun ruleExists(current: String?, rule: String): Boolean {
        val target = rule.trim()
        return current.orEmpty()
            .lines()
            .map { it.trim().removeSurrounding("\"") }
            .contains(target)
    }

    private fun toast(activity: Activity, message: String) {
        try {
            Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
        } catch (_: Throwable) {
        }
    }
}

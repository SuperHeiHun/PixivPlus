package com.heihun.pixivplus.feature.copyid

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.i18n.WorkText as W
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.util.DetailPagerResolver
import com.heihun.pixivplus.core.util.FeatureMenuOrder
import com.heihun.pixivplus.core.util.MenuHooks
import com.heihun.pixivplus.core.util.ReflectUtil
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.feature.ConfigurableFeature
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

/** 在作者页、插画页与小说页右上角菜单提供「复制 ID」，仅复制纯数字 ID 到剪贴板。 */
class CopyIdFeature : ConfigurableFeature("copy_id", "菜单复制 ID", ConfigKeys.COPY_ID_ENABLED) {

    private val activities = Collections.synchronizedMap(WeakHashMap<Activity, Unit>())
    private val fragments = Collections.synchronizedMap(WeakHashMap<Any, Unit>())
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun hook(host: Host) {
        if (host.versionName != "6.192.1") return
        hookAuthor(host)
        hookNovel(host)
        hookIllust(host)
        ModuleLog.i(displayName, "copy id hooks installed")
    }

    override fun onConfigChanged(host: Host) { refreshMenus() }

    override fun onLanguageChanged(host: Host) { refreshMenus() }

    private fun hookAuthor(host: Host) {
        val clazz = ReflectUtil.loadClass(host.classLoader, PROFILE_ACTIVITY) ?: run {
            ModuleLog.w(displayName, "UserProfileActivity not found, copy id author hook skipped")
            return
        }
        hookActivityOptionsMenu(clazz) { activity, menu ->
            syncMenu(menu) { copyId(activity, authorId(activity)) }
        }
    }

    private fun hookNovel(host: Host) {
        val clazz = ReflectUtil.loadClass(host.classLoader, NOVEL_ACTIVITY) ?: run {
            ModuleLog.w(displayName, "NovelTextActivity not found, copy id novel hook skipped")
            return
        }
        hookActivityOptionsMenu(clazz) { activity, menu ->
            syncMenu(menu) { copyId(activity, novelId(activity)) }
        }
    }

    private fun hookActivityOptionsMenu(clazz: Class<*>, sync: (Activity, Menu) -> Unit) {
        for (name in listOf("onCreateOptionsMenu", "onPrepareOptionsMenu")) {
            val method = ReflectUtil.findMethod(clazz, name, Menu::class.java) ?: continue
            try {
                XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (param.hasThrowable()) return
                        val activity = param.thisObject as? Activity ?: return
                        val menu = param.args.getOrNull(0) as? Menu ?: return
                        activities[activity] = Unit
                        try {
                            sync(activity, menu)
                        } catch (t: Throwable) {
                            ModuleLog.w(displayName, "copy id menu sync failed: ${t.javaClass.simpleName}")
                        }
                    }
                })
            } catch (t: Throwable) {
                ModuleLog.w(displayName, "hook $name failed", t)
            }
        }
    }

    private fun hookIllust(host: Host) {
        val clazz = sequenceOf("a44", "defpackage.a44")
            .mapNotNull { ReflectUtil.loadClass(host.classLoader, it) }.firstOrNull() ?: run {
                ModuleLog.w(displayName, "illust detail fragment not found, copy id illust hook skipped")
                return
            }
        if (ReflectUtil.findField(clazz, "L")?.type?.name != PIXIV_ILLUST_CLASS) return
        val create = ReflectUtil.findMethod(clazz, "onViewCreated", View::class.java, Bundle::class.java)
        if (create == null) {
            ModuleLog.w(displayName, "illust detail onViewCreated not found")
            return
        }
        val callback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (param.hasThrowable()) return
                val fragment = param.thisObject ?: return
                fragments[fragment] = Unit
                syncIllustMenu(fragment)
            }
        }
        try {
            XposedBridge.hookMethod(create, callback)
            ReflectUtil.findMethod(clazz, "B")?.let { XposedBridge.hookMethod(it, callback) }
        } catch (t: Throwable) {
            ModuleLog.w(displayName, "copy id illust hook failed", t)
        }
    }

    private fun syncIllustMenu(fragment: Any) {
        try {
            val root = ReflectUtil.invoke(fragment, ReflectUtil.findMethod(fragment.javaClass, "getView")) as? View ?: return
            val activity = DetailPagerResolver.activityOf(root.context) ?: return
            if (activity.javaClass.name !in ILLUST_ACTIVITIES) return
            val toolbar = ReflectUtil.readField(ReflectUtil.readField(fragment, "I"), "o") as? View ?: return
            val menu = MenuHooks.readMenu(toolbar) ?: return
            val ref = WeakReference(fragment)
            syncMenu(menu) { ref.get()?.let(::copyIllust) }
        } catch (t: Throwable) {
            ModuleLog.w(displayName, "copy id illust menu unavailable: ${t.javaClass.simpleName}")
        }
    }

    private fun syncMenu(menu: Menu, onClick: () -> Unit) {
        val enabled = isEnabledNow()
        val changed = MenuHooks.ensureItem(menu, ID_COPY_ID, FeatureMenuOrder.COPY_ID, W.COPY_ID())
        val item = menu.findItem(ID_COPY_ID) ?: return
        item.isVisible = enabled
        item.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        item.setOnMenuItemClickListener {
            if (isEnabledNow()) onClick()
            true
        }
        if (changed) ModuleLog.i(displayName, "copy id menu item added (total=${menu.size()})")
    }

    private fun refreshMenus() {
        val activityPages = synchronized(activities) { activities.keys.toList() }
        val illustPages = synchronized(fragments) { fragments.keys.toList() }
        val refresh = Runnable {
            for (fragment in illustPages) syncIllustMenu(fragment)
            for (activity in activityPages) {
                try {
                    if (!activity.isFinishing && !activity.isDestroyed) activity.invalidateOptionsMenu()
                } catch (t: Throwable) {
                    ModuleLog.w(displayName, "copy id menu refresh failed: ${t.javaClass.simpleName}")
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) refresh.run() else mainHandler.post(refresh)
    }

    private fun isEnabledNow(): Boolean = try {
        ConfigStoreRegistry.store.get(ConfigKeys.COPY_ID_ENABLED)
    } catch (_: Throwable) {
        false
    }

    private fun authorId(activity: Activity): Long? {
        val target = (ReflectUtil.readField(activity, "s") as? Number)?.toLong()
        val loaded = run {
            val model = ReflectUtil.invoke(activity, ReflectUtil.findMethod(activity.javaClass, "m")) ?: return@run null
            val stateFlow = ReflectUtil.readField(ReflectUtil.readField(model, "v"), "a") ?: return@run null
            val state = ReflectUtil.invoke(stateFlow, ReflectUtil.findMethod(stateFlow.javaClass, "getValue")) ?: return@run null
            val user = ReflectUtil.readField(state, "a") ?: return@run null
            if (user.javaClass.name != PIXIV_USER_CLASS) return@run null
            (ReflectUtil.readField(user, "id") as? Number)?.toLong()
        }
        return CopyIdPolicy.resolveId(target, loaded)
    }

    private fun novelId(activity: Activity): Long? {
        val target = (ReflectUtil.readField(activity, "q") as? Number)?.toLong()
        val loaded = ReflectUtil.readField(activity, "r")
            ?.takeIf { it.javaClass.name == PIXIV_NOVEL_CLASS }
            ?.let(::workId)
        return CopyIdPolicy.resolveId(target, loaded)
    }

    private fun copyIllust(fragment: Any) {
        val root = ReflectUtil.invoke(fragment, ReflectUtil.findMethod(fragment.javaClass, "getView")) as? View ?: return
        val activity = DetailPagerResolver.activityOf(root.context) ?: return
        val work = ReflectUtil.readField(fragment, "L") ?: return
        if (work.javaClass.name != PIXIV_ILLUST_CLASS) return
        copyId(activity, CopyIdPolicy.validId(workId(work)))
    }

    private fun workId(work: Any): Long? =
        (ReflectUtil.readField(work, "id") as? Number)?.toLong()
            ?: (ReflectUtil.invoke(work, ReflectUtil.findMethod(work.javaClass, "getId")) as? Number)?.toLong()

    private fun copyId(activity: Activity, id: Long?) {
        if (!isEnabledNow()) return
        val text = CopyIdPolicy.format(id)
        if (text == null) {
            toast(activity, W.COPY_ID_UNAVAILABLE())
            return
        }
        val copied = try {
            val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: error("clipboard unavailable")
            clipboard.setPrimaryClip(ClipData.newPlainText("PixivPlus", text))
            true
        } catch (t: Throwable) {
            ModuleLog.w(displayName, "copy id failed: ${t.javaClass.simpleName}")
            false
        }
        toast(activity, if (copied) W.COPY_ID_DONE(text) else W.COPY_ID_UNAVAILABLE())
    }

    private fun toast(activity: Activity, message: String) {
        try {
            Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
        } catch (_: Throwable) {
        }
    }

    private companion object {
        const val ID_COPY_ID = 0x00f70001
        const val PROFILE_ACTIVITY = "jp.pxv.android.feature.userprofile.activity.UserProfileActivity"
        const val NOVEL_ACTIVITY = "jp.pxv.android.feature.novelviewer.noveltext.NovelTextActivity"
        const val PIXIV_USER_CLASS = "jp.pxv.android.domain.commonentity.PixivUser"
        const val PIXIV_ILLUST_CLASS = "jp.pxv.android.domain.commonentity.PixivIllust"
        const val PIXIV_NOVEL_CLASS = "jp.pxv.android.domain.commonentity.PixivNovel"
        val ILLUST_ACTIVITIES = setOf(
            "jp.pxv.android.feature.illustviewer.detail.IllustDetailSingleActivity",
            "jp.pxv.android.feature.illustviewer.detail.IllustDetailPagerActivity"
        )
    }
}

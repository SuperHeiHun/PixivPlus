package com.heihun.pixivplus.feature.reconnect

import android.app.Activity
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.adapt.HostUiContract
import com.heihun.pixivplus.core.i18n.WorkText as W
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.net.ApiHooks
import com.heihun.pixivplus.core.net.HostConnections
import com.heihun.pixivplus.core.util.DetailPagerResolver
import com.heihun.pixivplus.core.util.FeatureMenuOrder
import com.heihun.pixivplus.core.util.ForegroundActivityTracker
import com.heihun.pixivplus.core.util.MenuHooks
import com.heihun.pixivplus.core.util.ReflectUtil
import com.heihun.pixivplus.feature.FeatureModule
import de.robv.android.xposed.XC_MethodHook
import com.heihun.pixivplus.feature.DiagnosticHookBridge as XposedBridge
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** 仅插画详情折叠菜单；调用宿主原下拉刷新流程，不重放账号写入请求。 */
class NetworkReconnectFeature : FeatureModule {
    override val id = "network_reconnect"
    override val displayName = "重连网络"
    private val fragments = WeakHashMap<Any, Unit>()
    private var contract: HostUiContract? = null
    private val reconnecting = AtomicBoolean(false)
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "plp-reconnect").apply { isDaemon = true } }

    override fun init(host: Host) { }
    override fun onConfigChanged(host: Host) { }
    override fun onLanguageChanged(host: Host) { fragments.keys.toList().forEach(::addMenu) }

    override fun hook(host: Host) {
        val profile = HostUiContract.forHost(host.versionName, host.versionCode)
        if (profile == null) {
            ModuleLog.w(displayName, "unsupported host; reconnect hook skipped")
            return
        }
        val clazz = ReflectUtil.loadClass(host.classLoader, profile.detailFragment) ?: return
        // 签名和字段双校验，避免对其他混淆类猜测调用。
        val workClass = ReflectUtil.findField(clazz, profile.workField)?.type ?: return
        if (workClass.name != profile.illustClass) return
        if (profile.workIdField != null && ReflectUtil.findField(workClass, profile.workIdField)?.type != Long::class.javaPrimitiveType) return
        val create = ReflectUtil.findMethod(clazz, "onViewCreated", View::class.java, android.os.Bundle::class.java) ?: return
        val refresh = ReflectUtil.findMethod(clazz, profile.refresh)?.takeIf { it.returnType == Void.TYPE } ?: return
        if (refresh.declaringClass.name.substringAfterLast('.') != profile.refreshOwner) return
        contract = profile
        ApiHooks.ensureInstalled(host)
        ForegroundActivityTracker.install(host.application)
        XposedBridge.hookMethod(create, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (param.hasThrowable()) return
                fragments[param.thisObject] = Unit
                addMenu(param.thisObject)
            }
        })
        // 宿主更新详情/菜单时补回条目，避免首次绑定或重建菜单后丢失。
        ReflectUtil.findMethod(clazz, profile.menuUpdate)?.takeIf { it.returnType == Void.TYPE }?.let { update ->
            XposedBridge.hookMethod(update, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) { addMenu(param.thisObject) }
            })
        }
        ModuleLog.i(displayName, "${host.versionName} illust detail overflow reconnect hook installed")
        com.heihun.pixivplus.feature.HookDiagnostics.installed()
    }

    private fun addMenu(fragment: Any) {
        try {
            val profile = contract ?: return
            val root = ReflectUtil.invoke(fragment, ReflectUtil.findMethod(fragment.javaClass, "getView")) as? View ?: return
            val activity = DetailPagerResolver.activityOf(root.context) ?: return
            if (activity.javaClass.name !in ACTIVITIES) return
            val binding = ReflectUtil.readField(fragment, "I") ?: return
            val toolbar = ReflectUtil.readField(binding, profile.toolbarField) as? View ?: return
            val menu = MenuHooks.readMenu(toolbar) ?: return
            MenuHooks.ensureItem(menu, ID_RECONNECT, FeatureMenuOrder.RECONNECT, W.RECONNECT_NETWORK())
            val ref = WeakReference(fragment)
            menu.findItem(ID_RECONNECT)?.apply {
                setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                setOnMenuItemClickListener {
                    ref.get()?.let(::reconnect)
                    true
                }
            }
        } catch (t: Throwable) {
            ModuleLog.w(displayName, "reconnect menu unavailable: ${t.javaClass.simpleName}")
        }
    }

    private fun workId(fragment: Any): Long? {
        val profile = contract ?: return null
        val work = ReflectUtil.readField(fragment, profile.workField) ?: return null
        if (work.javaClass.name != profile.illustClass) return null
        profile.workIdField?.let { return ReflectUtil.readField(work, it) as? Long }
        return ReflectUtil.invoke(work, ReflectUtil.findMethod(work.javaClass, "getId")) as? Long
    }

    private fun reconnect(fragment: Any) {
        val root = ReflectUtil.invoke(fragment, ReflectUtil.findMethod(fragment.javaClass, "getView")) as? View ?: return
        val activity = DetailPagerResolver.activityOf(root.context) ?: return
        val id = workId(fragment) ?: return
        if (!current(fragment, activity, id)) {
            toast(activity, W.RECONNECT_TARGET_CHANGED())
            return
        }
        if (!reconnecting.compareAndSet(false, true)) {
            toast(activity, W.RECONNECT_BUSY())
            return
        }
        toast(activity, W.RECONNECTING())
        // 清池可能需要锁/关闭 socket，不在 UI 线程执行。
        val ref = WeakReference(fragment)
        val owner = WeakReference(activity)
        executor.execute {
            try {
                HostConnections.noteClient(ApiHooks.hostClient())
                val count = HostConnections.evictIdle()
                ModuleLog.i(displayName, "idle connection pools evicted: $count")
                activity.runOnUiThread {
                    try {
                        val page = ref.get()
                        val screen = owner.get()
                        if (page == null || screen == null || !current(page, screen, id)) {
                            screen?.let { toast(it, W.RECONNECT_TARGET_CHANGED()) }
                        } else if (count == 0) toast(screen, W.RECONNECT_UNAVAILABLE())
                        else {
                            val profile = contract ?: error("missing contract")
                            val refresh = ReflectUtil.findMethod(page.javaClass, profile.refresh)
                                ?.takeIf { it.returnType == Void.TYPE && it.declaringClass.name.substringAfterLast('.') == profile.refreshOwner }
                                ?: error("missing refresh")
                            refresh.isAccessible = true
                            refresh.invoke(page)
                            // 请求结果仍由宿主呈现，不将开始重试说成网络已恢复。
                            toast(screen, W.RECONNECT_RETRY_STARTED())
                        }
                    } catch (t: Throwable) {
                        ModuleLog.w(displayName, "native refresh failed: ${t.javaClass.simpleName}")
                        owner.get()?.let { toast(it, W.RECONNECT_UNAVAILABLE()) }
                    } finally { reconnecting.set(false) }
                }
            } catch (t: Throwable) {
                reconnecting.set(false)
                owner.get()?.runOnUiThread { owner.get()?.let { toast(it, W.RECONNECT_UNAVAILABLE()) } }
                ModuleLog.w(displayName, "reconnect failed: ${t.javaClass.simpleName}")
            }
        }
    }

    private fun current(fragment: Any, activity: Activity, id: Long): Boolean {
        val view = ReflectUtil.invoke(fragment, ReflectUtil.findMethod(fragment.javaClass, "getView")) as? View
        val visible = ReflectUtil.invoke(fragment, ReflectUtil.findMethod(fragment.javaClass, "getUserVisibleHint")) == true
        return ReconnectPolicy.canRetry(id, workId(fragment), visible && view?.isAttachedToWindow == true &&
            view.isShown && ForegroundActivityTracker.isResumed(activity) &&
            DetailPagerResolver.currentIllustId(activity) == id)
    }

    private fun toast(activity: Activity, message: String) { Toast.makeText(activity, message, Toast.LENGTH_SHORT).show() }

    private companion object {
        const val ID_RECONNECT = 0x00f50001
        val ACTIVITIES = setOf(
            "jp.pxv.android.feature.illustviewer.detail.IllustDetailSingleActivity",
            "jp.pxv.android.feature.illustviewer.detail.IllustDetailPagerActivity"
        )
    }
}

package com.heihun.pixivplus.feature.menuorder

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Menu
import android.view.MenuItem
import com.heihun.pixivplus.adapt.HostVersionProfile
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.util.DetailPagerResolver
import com.heihun.pixivplus.core.util.ReflectUtil as R
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.feature.ConfigurableFeature
import de.robv.android.xposed.XC_MethodHook
import com.heihun.pixivplus.feature.DiagnosticHookBridge as XposedBridge
import java.util.WeakHashMap

/** Versioned native menu contracts; item identity and action slots remain untouched. */
class MenuOrderFeature : ConfigurableFeature("menu_order", "右上菜单自定义排序", ConfigKeys.MENU_ORDER_ENABLED) {
    private class State {
        val original = LinkedHashMap<String, Int>()
    }
    private val tracked = WeakHashMap<Any, State>()
    private val main = Handler(Looper.getMainLooper())
    private var profile: HostVersionProfile? = null

    override fun hook(host: Host) {
        val mapping = HostVersionProfile.forHost(host.versionName, host.versionCode) ?: return
        val type = R.loadClass(host.classLoader, mapping.menuClass) ?: return
        if (!Menu::class.java.isAssignableFrom(type) || R.findField(type, "f")?.type != java.util.ArrayList::class.java)
            return com.heihun.pixivplus.feature.HookDiagnostics.missing("Native menu class or item-list field does not match contract")
        val changed = R.findMethod(type, mapping.menuChanged, Boolean::class.javaPrimitiveType!!)
            ?.takeIf { it.returnType == Void.TYPE } ?: return
        val visible = R.findMethod(type, mapping.visibleItems)
            ?.takeIf { it.returnType == java.util.ArrayList::class.java } ?: return
        profile = mapping
        for (method in listOf(changed, visible)) {
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (Looper.myLooper() != Looper.getMainLooper()) return
                    try {
                        if (apply(param.thisObject) && method == changed) param.args[0] = true
                    } catch (t: Throwable) { ModuleLog.w(displayName, "menu ordering skipped", t) }
                }
            })
        }
        ModuleLog.i(displayName, "${host.versionName} native menu ordering hooks installed")
        com.heihun.pixivplus.feature.HookDiagnostics.installed()
    }

    private fun apply(target: Any): Boolean {
        val context = R.readField(target, "a") as? Context ?: return false
        val activity = DetailPagerResolver.activityOf(context) ?: return false
        val page = MenuPage.of(activity.javaClass.name) ?: return false
        val store = ConfigStoreRegistry.store
        if (!store.get(ConfigKeys.MENU_ORDER_ENABLED) && !tracked.containsKey(target)) return false
        val raw = R.readField(target, "f") as? java.util.ArrayList<*> ?: return false
        if (raw.any { it !is MenuItem }) return false
        val items = raw.filterIsInstance<MenuItem>()
        val catalog = MenuOrderCatalog.items(page)
        val moduleKeys = catalog.filter { it.moduleId != 0 }.associate { it.moduleId to it.key }
        fun key(item: MenuItem): String = moduleKeys[item.itemId] ?: try {
            context.resources.getResourceEntryName(item.itemId)
        } catch (_: Exception) { "unknown_${item.itemId}" }
        val keys = items.map(::key)
        // Scope to the verified overflow menus, never navigation drawers or unrelated popup menus.
        if ("menu_mute" !in keys || "menu_report" !in keys || when (page) {
            MenuPage.ILLUST -> "menu_edit" !in keys
            MenuPage.NOVEL -> "menu_setting" !in keys
            MenuPage.AUTHOR -> "menu_block" !in keys
        }) return false
        val state = tracked.getOrPut(target) { State() }
        keys.forEach { state.original.getOrPut(it) { state.original.size } }
        val defaults = items.sortedWith(compareBy<MenuItem> { it.order }.thenBy { state.original[key(it)] })
        val configured = store.get(page.key)
        val ordered = if (store.get(ConfigKeys.MENU_ORDER_ENABLED) && configured.isNotBlank()) {
            val eligibleKeys = catalog.map { it.key }.toSet()
            MenuOrderPolicy.reorder(defaults, ::key, { item ->
                key(item) in eligibleKeys && ((R.readField(item, "y") as? Int ?: 3) and 3) == 0
            }, MenuOrderPolicy.complete(configured, catalog.map { it.key }))
        } else defaults
        if (ordered.indices.all { ordered[it] === items[it] }) return false
        @Suppress("UNCHECKED_CAST")
        val list = raw as MutableList<MenuItem>
        ordered.forEachIndexed { index, item -> list[index] = item }
        // Rebuild visible items from f and invalidate the action cache for either verified version.
        R.findField(target.javaClass, "h")?.apply { isAccessible = true }?.setBoolean(target, true)
        R.findField(target.javaClass, "k")?.apply { isAccessible = true }?.setBoolean(target, true)
        return true
    }

    override fun onConfigChanged(host: Host) {
        main.post {
            tracked.keys.toList().forEach { menu ->
                try {
                    // The versioned change callback reorders before refreshing native presenters.
                    val notify = R.findMethod(menu.javaClass, profile?.menuChanged ?: return@forEach,
                        Boolean::class.javaPrimitiveType!!) ?: return@forEach
                    notify.isAccessible = true
                    notify.invoke(menu, true)
                } catch (t: Throwable) { ModuleLog.w(displayName, "refresh menu ordering failed", t) }
            }
        }
    }
}

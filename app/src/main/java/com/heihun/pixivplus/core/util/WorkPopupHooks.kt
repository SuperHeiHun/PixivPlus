package com.heihun.pixivplus.core.util

import android.app.Activity
import android.content.Context
import android.content.DialogInterface
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.feature.HookDiagnostics
import com.heihun.pixivplus.core.log.ModuleLog
import de.robv.android.xposed.XC_MethodHook
import com.heihun.pixivplus.feature.DiagnosticHookBridge as XposedBridge
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/** Only the verified work event's synchronous list dialog may receive module actions. */
object WorkPopupHooks {
    private data class Action(val label: () -> String, val enabled: (Any) -> Boolean, val click: (Activity, Any) -> Unit)
    private data class Target(val activity: Activity, val entity: Any, val event: Any, val owner: Any)
    private data class Restore(val params: Any, val labels: Any, val listener: Any)
    private val actions = CopyOnWriteArrayList<Action>()
    private val scope = WorkPopupScope<Target>()
    private val installed = AtomicBoolean(false)

    fun register(host: Host, label: () -> String, enabled: (Any) -> Boolean, click: (Activity, Any) -> Unit) {
        val consumer = HookDiagnostics.owner()
        HookDiagnostics.component("shared.work_popup", "WorkPopupHooks") {
            registerAction(host, { HookDiagnostics.callback(consumer, "work menu label", label) },
                { entity -> HookDiagnostics.callback(consumer, "work menu enabled") { enabled(entity) } },
                { activity, entity -> HookDiagnostics.callback(consumer, "work menu action") { click(activity, entity) } })
        }
    }

    private fun registerAction(host: Host, label: () -> String, enabled: (Any) -> Boolean, click: (Activity, Any) -> Unit) {
        val contract = WorkPopupHostContract.forHost(host.versionName, host.versionCode) ?: return
        ForegroundActivityTracker.install(host.application)
        actions.add(Action(label, enabled, click))
        if (!installed.compareAndSet(false, true)) return
        val anchors = contract.resolve(host.classLoader)
        if (anchors == null) {
            installed.set(false)
            ModuleLog.w("WorkPopupHooks", "work menu anchors unavailable")
            return
        }
        XposedBridge.hookMethod(anchors.event, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                var target: Target? = null
                try {
                    val event = param.args.firstOrNull()
                    val entity = ReflectUtil.readField(event, "a")
                    val context = ReflectUtil.readField(param.thisObject, "a") as? Context
                    val activity = context?.let(DetailPagerResolver::activityOf)
                    if (event != null && contract.accepts(entity) && activity != null &&
                        ForegroundActivityTracker.isResumed(activity))
                        target = Target(activity, entity!!, event, param.thisObject)
                } catch (t: Throwable) {
                    ModuleLog.w("WorkPopupHooks", "work menu target unavailable", t)
                }
                param.setObjectExtra("pixivplus.popupScope", scope.enter(target))
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                @Suppress("UNCHECKED_CAST")
                val frame = param.getObjectExtra("pixivplus.popupScope") as? WorkPopupScope.Frame<Target> ?: return
                scope.exit(frame)
            }
        })
        XposedBridge.hookMethod(anchors.create, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val current = scope.current() ?: return
                var saved: Restore? = null
                try {
                    val params = ReflectUtil.readField(param.thisObject, "a") ?: return
                    val labels = ReflectUtil.readField(params, "p") as? Array<*> ?: return
                    val original = ReflectUtil.readField(params, "r") as? DialogInterface.OnClickListener ?: return
                    if (!contract.matchesListener(original, current.owner, current.event, current.entity) ||
                        labels.any { it !is CharSequence } || !ForegroundActivityTracker.isResumed(current.activity)) return
                    val extra = actions.filter { it.enabled(current.entity) }
                    if (extra.isEmpty()) return
                    val items = WorkPopupItems(labels.map { it as CharSequence }, extra) { it.label() }
                    val once = AtomicBoolean(false)
                    saved = Restore(params, labels, original)
                    param.setObjectExtra("pixivplus.popupRestore", saved)
                    set(params, "p", items.labels)
                    set(params, "r", DialogInterface.OnClickListener { dialog, which ->
                        if (items.isHostIndex(which)) original.onClick(dialog, which)
                        else items.action(which)?.let { action ->
                            if (!once.compareAndSet(false, true)) return@let
                            dialog.dismiss()
                            current.activity.window.decorView.post {
                                if (!current.activity.isFinishing && !current.activity.isDestroyed &&
                                    ForegroundActivityTracker.isResumed(current.activity) && action.enabled(current.entity)) {
                                    action.click(current.activity, current.entity)
                                }
                            }
                        }
                    })
                } catch (t: Throwable) {
                    saved?.let(::restore)
                    ModuleLog.w("WorkPopupHooks", "work menu injection failed", t)
                }
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                // Native item-click listeners retain params and read r at click time.
                // Keep the wrapper for this dialog; only a failed create rolls back the builder.
                if (param.hasThrowable()) (param.getObjectExtra("pixivplus.popupRestore") as? Restore)?.let(::restore)
            }
        })
        ModuleLog.i("WorkPopupHooks", "${host.versionName} scoped work action dialog hooks installed")
        HookDiagnostics.installed()
    }

    private fun set(target: Any, name: String, value: Any) {
        checkNotNull(ReflectUtil.findField(target.javaClass, name)).apply { isAccessible = true }.set(target, value)
    }

    private fun restore(saved: Restore) {
        try {
            set(saved.params, "p", saved.labels)
            set(saved.params, "r", saved.listener)
        } catch (t: Throwable) {
            ModuleLog.w("WorkPopupHooks", "restoring work menu builder failed", t)
        }
    }
}

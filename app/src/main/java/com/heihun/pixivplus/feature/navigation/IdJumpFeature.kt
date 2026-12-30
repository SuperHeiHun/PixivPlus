package com.heihun.pixivplus.feature.navigation

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.adapt.HostUiContract
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.util.ForegroundActivityTracker
import com.heihun.pixivplus.core.util.ReflectUtil
import com.heihun.pixivplus.feature.FeatureModule
import com.heihun.pixivplus.ui.panel.IdJumpDialog
import de.robv.android.xposed.XC_MethodHook
import com.heihun.pixivplus.feature.DiagnosticHookBridge as XposedBridge
import java.lang.ref.WeakReference

/** 只为主界面的导航按钮添加长按，不替换原点击、不拦截详情页返回按钮。 */
class IdJumpFeature : FeatureModule {
    override val id = "id_jump"
    override val displayName = "ID 跳转"
    override fun init(host: Host) { }
    override fun onConfigChanged(host: Host) { }

    override fun hook(host: Host) {
        val contract = HostUiContract.forHost(host.versionName, host.versionCode) ?: return
        val main = ReflectUtil.loadClass(host.classLoader, "jp.pxv.android.MainActivity") ?: return
        val callback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (param.hasThrowable() || param.thisObject.javaClass != main) return
                val activity = param.thisObject as? Activity ?: return
                activity.window.decorView.post { attach(activity, contract) }
            }
        }
        ReflectUtil.findMethod(main, "onCreate", Bundle::class.java)?.let { XposedBridge.hookMethod(it, callback) }
        ReflectUtil.findMethod(main, "onResume")?.let { XposedBridge.hookMethod(it, callback) }
        ModuleLog.i("IdJump", "main navigation long-press hooks installed")
        com.heihun.pixivplus.feature.HookDiagnostics.installed()
    }

    private fun attach(activity: Activity, contract: HostUiContract) {
        if (activity.isFinishing || activity.isDestroyed) return
        try {
            val toolbarId = activity.resources.getIdentifier(contract.toolbarResource, "id", Host.PACKAGE)
            if (toolbarId == 0) return
            val toolbar = activity.findViewById<ViewGroup>(toolbarId) ?: return
            if (toolbar.javaClass.name != "com.google.android.material.appbar.MaterialToolbar") return
            // Both local APKs expose this getter/field; never guess by coordinates or child order.
            val button = (ReflectUtil.invoke(toolbar, ReflectUtil.findMethod(toolbar.javaClass, contract.navigationGetter))
                ?: ReflectUtil.readField(toolbar, contract.navigationField)) as? View ?: return
            if (button.parent !== toolbar) return
            val owner = WeakReference(activity)
            button.setOnLongClickListener { view ->
                val source = owner.get() ?: return@setOnLongClickListener false
                if (!view.isAttachedToWindow || !view.isShown || !ForegroundActivityTracker.isResumed(source))
                    return@setOnLongClickListener false
                IdJumpDialog.show(source)
                true
            }
        } catch (t: Exception) { ModuleLog.w("IdJump", "navigation button binding failed", t) }
    }
}

package com.heihun.pixivplus.feature.navigation

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.util.ForegroundActivityTracker
import com.heihun.pixivplus.core.util.ReflectUtil
import com.heihun.pixivplus.feature.FeatureModule
import com.heihun.pixivplus.ui.panel.IdJumpDialog
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.lang.ref.WeakReference

/** 只为主界面的导航按钮添加长按，不替换原点击、不拦截详情页返回按钮。 */
class IdJumpFeature : FeatureModule {
    override val id = "id_jump"
    override val displayName = "ID 跳转"
    override fun init(host: Host) { }
    override fun onConfigChanged(host: Host) { }

    override fun hook(host: Host) {
        if (host.versionName != "6.192.1") return
        val main = ReflectUtil.loadClass(host.classLoader, "jp.pxv.android.MainActivity") ?: return
        val callback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (param.hasThrowable() || param.thisObject.javaClass != main) return
                val activity = param.thisObject as? Activity ?: return
                activity.window.decorView.post { attach(activity) }
            }
        }
        ReflectUtil.findMethod(main, "onCreate", Bundle::class.java)?.let { XposedBridge.hookMethod(it, callback) }
        ReflectUtil.findMethod(main, "onResume")?.let { XposedBridge.hookMethod(it, callback) }
        ModuleLog.i("IdJump", "main navigation long-press hooks installed")
    }

    private fun attach(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        try {
            val toolbarId = activity.resources.getIdentifier("tool_bar", "id", Host.PACKAGE)
            if (toolbarId == 0) return
            val toolbar = activity.findViewById<ViewGroup>(toolbarId) ?: return
            if (toolbar.javaClass.name != "com.google.android.material.appbar.MaterialToolbar") return
            // 6.192.1 Toolbar 的导航按钮字段为 d；绝不按坐标或第一个 ImageButton 猜测。
            val button = (ReflectUtil.invoke(toolbar, ReflectUtil.findMethod(toolbar.javaClass, "getNavButtonView"))
                ?: ReflectUtil.readField(toolbar, "d")) as? View ?: return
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

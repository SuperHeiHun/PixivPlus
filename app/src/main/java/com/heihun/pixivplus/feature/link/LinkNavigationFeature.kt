package com.heihun.pixivplus.feature.link

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.translate.CaptionLinks
import com.heihun.pixivplus.core.translate.LinkNavigationPolicy
import com.heihun.pixivplus.feature.ConfigurableFeature
import com.heihun.pixivplus.ui.LinkNavigator
import de.robv.android.xposed.XC_MethodHook
import com.heihun.pixivplus.feature.DiagnosticHookBridge as XposedBridge

/** 只处理宿主发起的网页 ACTION_VIEW，不拦截内部 Activity、登录回调或后台网络。 */
class LinkNavigationFeature : ConfigurableFeature("link_navigation", "外链打开确认", ConfigKeys.EXTERNAL_LINK_CONFIRM_ENABLED) {
    override fun hook(host: Host) {
        val method = Activity::class.java.getDeclaredMethod("startActivity", Intent::class.java, Bundle::class.java)
        XposedBridge.hookMethod(method, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (LinkNavigator.isDispatching()) return
                val activity = param.thisObject as? Activity ?: return
                if (activity.packageName != Host.PACKAGE) return
                val intent = param.args[0] as? Intent ?: return
                if (intent.action != Intent.ACTION_VIEW || intent.component != null || intent.selector != null) return
                val raw = intent.dataString ?: return
                if (!raw.startsWith("https://", true) && !raw.startsWith("http://", true)) return
                val original = LinkNavigationPolicy.originalUrl(raw)
                if (original == null) {
                    // 仅阻止真实 jump 的非法目标，不改变其他宿主无法解析的网页行为。
                    val uri = intent.data ?: return
                    if (uri.host in setOf("pixiv.net", "www.pixiv.net") && uri.path == "/jump.php") param.result = null
                    return
                }
                val link = CaptionLinks.fromUrl(original, 0, original.length) ?: return
                val args = param.args.clone()
                val copy = Intent(intent).setData(Uri.parse(original))
                if (original != raw && copy.`package` == Host.PACKAGE) copy.setPackage(null)
                args[0] = copy
                param.result = null
                LinkNavigator.dispatch(activity, link) {
                    try { XposedBridge.invokeOriginalMethod(method, activity, args) }
                    catch (_: Exception) { android.widget.Toast.makeText(activity,
                        com.heihun.pixivplus.core.i18n.WorkText.CAPTION_LINK_OPEN_FAILED(), android.widget.Toast.LENGTH_LONG).show() }
                }
            }
        })
        com.heihun.pixivplus.feature.HookDiagnostics.installed()
    }
}

package com.heihun.pixivplus.feature.pawchive

import android.app.Activity
import android.view.Menu
import android.view.MenuItem
import android.widget.Toast
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.i18n.WorkText as W
import com.heihun.pixivplus.core.translate.CaptionLinks
import com.heihun.pixivplus.core.util.ForegroundActivityTracker
import com.heihun.pixivplus.core.util.ReflectUtil
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.feature.ConfigurableFeature
import com.heihun.pixivplus.ui.LinkNavigator
import com.heihun.pixivplus.ui.UiKit
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge

/** 从当前作者实体读取名称和简介，点击选择后才把关键词发往外部网站。 */
class PawchiveSearchFeature : ConfigurableFeature("pawchive_search", "Pawchive 作者搜索", ConfigKeys.PAWCHIVE_SEARCH_ENABLED) {
    private companion object { const val ID_PAWCHIVE_SEARCH = 0x00f60001 }
    override fun hook(host: Host) {
        if (host.versionName != "6.192.1") return
        val clazz = ReflectUtil.loadClass(host.classLoader,
            "jp.pxv.android.feature.userprofile.activity.UserProfileActivity") ?: return
        for (name in listOf("onCreateOptionsMenu", "onPrepareOptionsMenu")) {
            val method = ReflectUtil.findMethod(clazz, name, Menu::class.java) ?: continue
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (param.hasThrowable()) return
                    val menu = param.args[0] as? Menu ?: return
                    val item = menu.findItem(ID_PAWCHIVE_SEARCH) ?: menu.add(Menu.NONE, ID_PAWCHIVE_SEARCH, 10400, W.PAWCHIVE_SEARCH())
                    item.title = W.PAWCHIVE_SEARCH()
                    item.isVisible = isEnabled(ConfigStoreRegistry.store)
                    item.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                }
            })
        }
        val selected = ReflectUtil.findMethod(clazz, "onOptionsItemSelected", MenuItem::class.java) ?: return
        XposedBridge.hookMethod(selected, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if ((param.args[0] as? MenuItem)?.itemId != ID_PAWCHIVE_SEARCH) return
                param.result = true
                val activity = param.thisObject as? Activity ?: return
                if (isEnabled(ConfigStoreRegistry.store)) show(activity)
            }
        })
    }

    private fun currentUser(activity: Activity): Any? {
        val model = ReflectUtil.invoke(activity, ReflectUtil.findMethod(activity.javaClass, "m")) ?: return null
        val stateFlow = ReflectUtil.readField(ReflectUtil.readField(model, "v"), "a") ?: return null
        val state = ReflectUtil.invoke(stateFlow, ReflectUtil.findMethod(stateFlow.javaClass, "getValue")) ?: return null
        val user = ReflectUtil.readField(state, "a") ?: return null
        if (user.javaClass.name != "jp.pxv.android.domain.commonentity.PixivUser") return null
        val id = ReflectUtil.readField(user, "id") as? Long ?: return null
        return user.takeIf { id > 0 && id == ReflectUtil.readField(activity, "s") }
    }

    private fun show(activity: Activity) {
        val user = currentUser(activity)
        if (user == null) {
            Toast.makeText(activity, W.PAWCHIVE_USER_UNAVAILABLE(), Toast.LENGTH_LONG).show()
            return
        }
        val id = ReflectUtil.readField(user, "id")
        val name = ReflectUtil.readField(user, "name") as? String
        val names = PawchiveSearchPolicy.registrationNames(ReflectUtil.readField(user, "comment") as? String ?: "")
        val dialog = UiKit.dialog(activity)
        val root = UiKit.dialogSurface(activity)
        root.addView(UiKit.dialogHeader(activity, W.PAWCHIVE_SEARCH(), W.PAWCHIVE_SEARCH_HINT()) {
            UiKit.dismissAnimated(dialog, root)
        })
        fun add(label: String, query: String) {
            root.addView(UiKit.buttonRow(activity, label) {
                val url = PawchiveSearchPolicy.searchUrl(query) ?: return@buttonRow
                if (!isEnabled(ConfigStoreRegistry.store) || !ForegroundActivityTracker.isResumed(activity) ||
                    ReflectUtil.readField(currentUser(activity), "id") != id) return@buttonRow
                UiKit.dismissAnimated(dialog, root)
                CaptionLinks.fromUrl(url, 0, url.length)?.let { LinkNavigator.dispatch(activity, it) }
            })
        }
        if (!name.isNullOrBlank()) add(W.PAWCHIVE_BY_USERNAME(name), name)
        for (registration in names) add(W.PAWCHIVE_BY_REGISTRATION(registration), registration)
        if (names.isEmpty()) root.addView(UiKit.infoRow(activity, W.PAWCHIVE_FANBOX_LABEL(), W.PAWCHIVE_NO_FANBOX()))
        dialog.setContentView(root)
        dialog.show()
        UiKit.applyDialogWidth(dialog, 0.9f, 460)
        UiKit.animateDialogIn(root)
    }
}

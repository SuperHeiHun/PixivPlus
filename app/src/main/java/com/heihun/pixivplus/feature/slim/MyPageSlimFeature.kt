package com.heihun.pixivplus.feature.slim

import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.i18n.DrawerText as D
import com.heihun.pixivplus.core.i18n.SettingsText as S
import com.heihun.pixivplus.core.i18n.SlimText as Slim
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.util.ReflectUtil
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.feature.ConfigurableFeature
import de.robv.android.xposed.XC_MethodHook
import com.heihun.pixivplus.feature.DiagnosticHookBridge as XposedBridge
import java.util.ArrayDeque

/** 仅针对首页底栏的 MyPage Compose，不处理 UserProfile 或按全局文本删除 View。 */
class MyPageSlimFeature : ConfigurableFeature("my_page_slim", "个人首页精简", ConfigKeys.MY_PAGE_SLIM_ENABLED) {
    companion object {
        internal val labels = linkedMapOf("premium" to Slim.PREMIUM, "upload" to Slim.UPLOAD,
            "works" to D.YOUR_WORKS, "collection" to D.BOOKMARKS, "history" to S.HISTORY,
            "marker" to D.NOVEL_MARKER, "following" to D.FOLLOWING, "follower" to D.FOLLOWERS,
            "mypixiv" to D.MY_PIXIV, "mute" to D.MUTE_SETTINGS, "help" to D.SUPPORT, "about" to D.ABOUT_PIXIV)
    }

    private data class Frame(val state: Any, val action: Any, val composer: Any, val hidden: Set<String>, val labels: Map<String, String>)
    private val frames = ThreadLocal<ArrayDeque<Frame>>()

    override fun hook(host: Host) {
        val contract = MyPageHostContract.forHost(host.versionName, host.versionCode)
        if (contract == null) {
            ModuleLog.w(displayName, "unsupported host mapping; original MyPage retained")
            return
        }
        val clazz = ReflectUtil.loadClass(host.classLoader, contract.owner) ?: return
        val root = clazz.declaredMethods.singleOrNull(contract.root::matches) ?: return
        val stateType = root.parameterTypes[1]
        val getter = ReflectUtil.findMethod(stateType, contract.userGetter) ?: return
        if (getter.returnType.name != "jp.pxv.android.feature.mypage.model.MyPageUser") return
        val row = clazz.declaredMethods.singleOrNull(contract.row::matches) ?: return
        val premium = clazz.declaredMethods.singleOrNull(contract.premium::matches) ?: return

        XposedBridge.hookMethod(root, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val context = Host.context() ?: return
                val translated = MyPageSlimPolicy.rowResources.mapNotNull { (key, resource) ->
                    val id = context.resources.getIdentifier(resource, "string", Host.PACKAGE)
                    if (id == 0) null else key to context.getString(id)
                }.toMap()
                val store = ConfigStoreRegistry.store
                val stack = frames.get() ?: ArrayDeque<Frame>().also { frames.set(it) }
                val frame = Frame(param.args[1], param.args[2], param.args[4],
                    MyPageSlimPolicy.hidden(isEnabled(store), BottomSlimPolicy.parse(store.get(ConfigKeys.MY_PAGE_SLIM_ITEMS))), translated)
                param.setObjectExtra("plp_mypage_frame", frame)
                stack.addLast(frame)
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                val stack = frames.get() ?: return
                val frame = param.getObjectExtra("plp_mypage_frame") as? Frame ?: return
                if (stack.peekLast() === frame) stack.removeLast()
                if (stack.isEmpty()) frames.remove()
            }
        })
        XposedBridge.hookMethod(row, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val frame = frames.get()?.peekLast() ?: return
                if (frame.composer !== param.args[5] || frame.hidden.isEmpty()) return
                val icon = (param.args[1] as? Int)?.let { id ->
                    try { Host.context()?.resources?.getResourceEntryName(id) } catch (_: Exception) { null }
                }
                val key = MyPageSlimPolicy.rowKey(icon, param.args[2] as? String ?: return, frame.labels)
                if (key != null && key in frame.hidden) param.result = null
            }
        })
        XposedBridge.hookMethod(premium, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val frame = frames.get()?.peekLast() ?: return
                if (frame.state === param.args[1] && frame.composer === param.args[3] && "premium" in frame.hidden) {
                    param.result = null
                }
            }
        })
        // 投稿按钮是独立 Compose Button，双重校验其内容 lambda 和所属 MyPage action。
        val buttonClass = ReflectUtil.loadClass(host.classLoader, contract.buttonOwner)
        val uploadContent = ReflectUtil.loadClass(host.classLoader, contract.contentOwner)
            ?.let { ReflectUtil.readStaticField(it, contract.contentField) }
        val button = buttonClass?.declaredMethods?.singleOrNull(contract.button::matches)
        val uploadAction = ReflectUtil.loadClass(host.classLoader, contract.uploadAction)
        val validAction = uploadAction != null &&
            ReflectUtil.findField(uploadAction, "a")?.type?.name == contract.variantType &&
            ReflectUtil.findField(uploadAction, "b")?.type == root.parameterTypes[2]
        if (button != null && uploadContent != null && validAction && button.parameterTypes[8].isInstance(uploadContent)) XposedBridge.hookMethod(button, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val frame = frames.get()?.peekLast() ?: return
                if ("upload" !in frame.hidden || frame.composer !== param.args[9] || param.args[8] !== uploadContent) return
                val action = param.args[0] ?: return
                if (action.javaClass == uploadAction && ReflectUtil.readField(action, "b") === frame.action &&
                    MyPageSlimPolicy.isUploadVariant(ReflectUtil.readField(action, "a"), contract.uploadVariant)) {
                    param.result = null
                }
            }
        }) else ModuleLog.w(displayName, "MyPage upload contract unavailable; original upload button retained")
        ModuleLog.i(displayName, "${host.versionName} MyPage-only Compose hooks installed")
        com.heihun.pixivplus.feature.HookDiagnostics.installed()
    }
}

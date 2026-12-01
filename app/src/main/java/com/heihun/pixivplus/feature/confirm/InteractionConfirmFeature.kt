package com.heihun.pixivplus.feature.confirm

import android.app.Activity
import android.os.Looper
import android.view.View
import android.widget.Toast
import android.widget.PopupMenu
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.i18n.InteractionText as I
import com.heihun.pixivplus.core.i18n.Text
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.net.ApiHooks
import com.heihun.pixivplus.core.util.DetailPagerResolver
import com.heihun.pixivplus.core.util.ReflectUtil
import com.heihun.pixivplus.core.util.ForegroundActivityTracker
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.feature.ConfigurableFeature
import com.heihun.pixivplus.ui.panel.ConfirmDialog
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.util.WeakHashMap

/** 只拦截已验证的用户点击，不挂起网络/协程，不自行发送账号修改请求。 */
class InteractionConfirmFeature : ConfigurableFeature(
    "interaction_confirm", "互动操作确认", ConfigKeys.INTERACTION_CONFIRM_ENABLED
) {
    private val pending = WeakHashMap<Activity, InteractionPolicy.Once>()
    private val bookmarkApproval = BookmarkClickApproval()

    override fun hook(host: Host) {
        if (host.versionName != "6.192.1") {
            ModuleLog.w(displayName, "unsupported host; interaction hooks skipped")
            return
        }
        ForegroundActivityTracker.install(host.application)
        val prefix = "jp.pxv.android.feature.component.androidview.button."
        hookButton(host, prefix + "LikeButton") { bookmarkTarget(it, "e") }
        hookButton(host, prefix + "FloatingLikeButton") { bookmarkTarget(it, "w") }
        hookLikeClickWrapper(host)
        hookButton(host, prefix + "FollowButton", ::followTarget)
        hookWatchlistButtons(host)
        hookWatchlistRemovalMenu(host)
    }

    private fun hookButton(host: Host, name: String, target: (View) -> InteractionTarget?) {
        val clazz = ReflectUtil.loadClass(host.classLoader, name) ?: return
        val click = ReflectUtil.findMethod(clazz, "onClick", View::class.java)?.takeIf { it.returnType == Void.TYPE } ?: return
        XposedBridge.hookMethod(click, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val button = param.thisObject as? View ?: return
                if (bookmarkApproval.permits(button, target(button))) return
                val args = param.args.clone()
                if (confirm(button, { target(button) }) {
                    XposedBridge.invokeOriginalMethod(click, button, args)
                }) param.result = null
            }
        })
        ModuleLog.i(displayName, "click hook installed: ${clazz.simpleName}")
    }

    private fun hookLikeClickWrapper(host: Host) {
        val clazz = sequenceOf("q0", "defpackage.q0")
            .mapNotNull { ReflectUtil.loadClass(host.classLoader, it) }.firstOrNull() ?: return
        val click = ReflectUtil.findMethod(clazz, "onClick", View::class.java) ?: return
        XposedBridge.hookMethod(click, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                // az4.setOnClickListener 的 q0 变体13先改变 LikeHeart，再调用 LikeButton。
                // 仅处理这一已验证的按钮/回调组合，不拦截 q0 的其他菜单或点击变体。
                if (ReflectUtil.readField(param.thisObject, "a") != 13) return
                val button = ReflectUtil.readField(param.thisObject, "b") as? View ?: return
                if (button.javaClass.name != "jp.pxv.android.feature.component.androidview.button.LikeButton") return
                if (ReflectUtil.readField(param.thisObject, "c") !== button) return
                val expected = bookmarkTarget(button, "e") ?: return
                if (bookmarkApproval.permits(button, expected)) return
                val wrapper = param.thisObject
                val args = param.args.clone()
                if (confirm(button, {
                    // 弹窗期间列表复用或替换监听器后，不再重放旧包装器。
                    val info = ReflectUtil.readField(button, "mListenerInfo")
                    if (ReflectUtil.readField(info, "mOnClickListener") === wrapper) bookmarkTarget(button, "e") else null
                }) {
                    bookmarkApproval.replay(button, expected) {
                        XposedBridge.invokeOriginalMethod(click, wrapper, args)
                    }
                }) param.result = null
            }
        })
        ModuleLog.i(displayName, "LikeButton outer animation/click wrapper hook installed")
    }

    private fun bookmarkTarget(button: View, field: String): InteractionTarget? {
        val work = ReflectUtil.readField(button, field) ?: return null
        val kind = when (work.javaClass.name) {
            "jp.pxv.android.domain.commonentity.PixivIllust" -> "illust"
            "jp.pxv.android.domain.commonentity.PixivNovel" -> "novel"
            else -> return null
        }
        return BookmarkTargetReader.read(work, kind)
    }

    private fun followTarget(button: View): InteractionTarget? {
        val user = ReflectUtil.readField(button, "d") ?: return null
        // 被屏蔽用户的按钮实际执行解除屏蔽，不属于关注操作。
        if (ReflectUtil.readField(user, "isAccessBlockingUser") == true) return null
        val id = ReflectUtil.readField(user, "id") as? Long ?: return null
        val followed = ReflectUtil.readField(user, "isFollowed") as? Boolean ?: return null
        return InteractionTarget("user", id, if (followed) InteractionAction.FOLLOW_REMOVE else InteractionAction.FOLLOW_ADD)
    }

    private fun hookWatchlistButtons(host: Host) {
        val clazz = sequenceOf("sf0", "defpackage.sf0").mapNotNull { ReflectUtil.loadClass(host.classLoader, it) }.firstOrNull() ?: return
        val bind = clazz.declaredMethods.singleOrNull {
            it.name == "p" && it.parameterCount == 7 && it.parameterTypes[0] == Long::class.javaPrimitiveType &&
                it.parameterTypes[1] == Boolean::class.javaPrimitiveType && it.returnType == Void.TYPE
        } ?: return
        XposedBridge.hookMethod(bind, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val owner = param.thisObject as? View ?: return
                val binding = ReflectUtil.invoke(owner, ReflectUtil.findMethod(owner.javaClass, "getBinding")) ?: return
                wrapWatchlistButton(owner, ReflectUtil.readField(binding, "b") as? View ?: return, false)
                wrapWatchlistButton(owner, ReflectUtil.readField(binding, "c") as? View ?: return, true)
            }
        })
        ModuleLog.i(displayName, "manga/novel watchlist click wrappers installed")
    }

    private fun wrapWatchlistButton(owner: View, button: View, removing: Boolean) {
        val info = ReflectUtil.readField(button, "mListenerInfo") ?: return
        val original = ReflectUtil.readField(info, "mOnClickListener") as? View.OnClickListener ?: return
        if (original is WatchlistClick) return
        button.setOnClickListener(WatchlistClick(owner, original, removing))
    }

    private inner class WatchlistClick(
        val owner: View, val original: View.OnClickListener, val removing: Boolean
    ) : View.OnClickListener {
        override fun onClick(view: View) {
            val read = {
                val id = ReflectUtil.readField(owner, "r") as? Long
                if (id == null || !view.isShown) null else InteractionTarget(
                    owner.javaClass.name, id,
                    if (removing) InteractionAction.WATCHLIST_REMOVE else InteractionAction.WATCHLIST_ADD
                )
            }
            if (!confirm(view, read) { original.onClick(view) }) original.onClick(view)
        }
    }

    private data class WatchlistMenuScope(val anchor: View, val item: Any, val opener: Any)
    private val watchlistMenuScope = ThreadLocal<WatchlistMenuScope?>()

    private fun hookWatchlistRemovalMenu(host: Host) {
        val clazz = sequenceOf("a34", "defpackage.a34").mapNotNull { ReflectUtil.loadClass(host.classLoader, it) }.firstOrNull() ?: return
        val click = ReflectUtil.findMethod(clazz, "onClick", View::class.java) ?: return
        XposedBridge.hookMethod(click, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                param.setObjectExtra("plp_previous_scope", watchlistMenuScope.get())
                val variant = ReflectUtil.readField(param.thisObject, "a") as? Int
                val item = ReflectUtil.readField(param.thisObject, "e")
                val view = param.args[0] as? View
                if (variant in listOf(2, 3) && item != null && view != null &&
                    item.javaClass.name.substringAfterLast('.') in listOf("h26", "j26")) {
                    watchlistMenuScope.set(WatchlistMenuScope(view, item, param.thisObject))
                } else watchlistMenuScope.remove()
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                val previous = param.getObjectExtra("plp_previous_scope") as? WatchlistMenuScope
                if (previous == null) watchlistMenuScope.remove() else watchlistMenuScope.set(previous)
            }
        })
        val setter = PopupMenu::class.java.getDeclaredMethod("setOnMenuItemClickListener", PopupMenu.OnMenuItemClickListener::class.java)
        XposedBridge.hookMethod(setter, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val scope = watchlistMenuScope.get() ?: return
                val original = param.args[0] as? PopupMenu.OnMenuItemClickListener ?: return
                param.args[0] = PopupMenu.OnMenuItemClickListener { menuItem ->
                    val name = try { scope.anchor.resources.getResourceEntryName(menuItem.itemId) } catch (_: Exception) { "" }
                    if (name != "menu_watchlist_delete") original.onMenuItemClick(menuItem)
                    else {
                        val read = {
                            val info = ReflectUtil.readField(scope.anchor, "mListenerInfo")
                            val sameBinding = ReflectUtil.readField(info, "mOnClickListener") === scope.opener
                            val model = ReflectUtil.readField(scope.item, "b")
                            val id = ReflectUtil.readField(model, "d") as? Long
                            if (!sameBinding || id == null) null else InteractionTarget(
                                scope.item.javaClass.name, id, InteractionAction.WATCHLIST_REMOVE
                            )
                        }
                        if (!confirm(scope.anchor, read) { original.onMenuItemClick(menuItem) }) original.onMenuItemClick(menuItem)
                        else true
                    }
                }
            }
        })
        ModuleLog.i(displayName, "watchlist list removal menu hook installed")
    }

    /** true = 已消费点击（显示弹窗、已有弹窗或安全阻止），false = 沿用宿主。 */
    private fun confirm(view: View, read: () -> InteractionTarget?, replay: () -> Unit): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) return false
        val store = ConfigStoreRegistry.store
        if (!store.get(ConfigKeys.INTERACTION_CONFIRM_ENABLED)) return false
        val expected = read() ?: return false
        if (!InteractionPolicy.needsConfirmation(true, store.get(expected.action.configKey))) return false
        val activity = DetailPagerResolver.activityOf(view.context) ?: return false
        if (pending.containsKey(activity)) return true
        if (!view.isEnabled || !view.isShown || activity.isFinishing || activity.isDestroyed) return true
        val once = InteractionPolicy.Once()
        // 会话令牌只在本次弹窗闭包内比较，不记录、不落盘；刷新/换号后要求重新点击。
        val session = ApiHooks.authorizationToken()
        pending[activity] = once
        val actionLabel = Text(expected.action.textKey)()
        val shown = ConfirmDialog.show(activity, I.CONFIRM_TITLE(), I.CONFIRM_MESSAGE(actionLabel),
            actionLabel, danger = expected.action.removing,
            onDismiss = { if (pending[activity] === once) pending.remove(activity) }) {
            if (once.consume()) {
                val active = session == ApiHooks.authorizationToken() && ForegroundActivityTracker.isResumed(activity) && view.isAttachedToWindow &&
                    view.isShown && view.isEnabled && activity.window.decorView.windowVisibility == View.VISIBLE
                if (InteractionPolicy.canReplay(expected, read(), active)) {
                    try { replay() } catch (t: Throwable) {
                        ModuleLog.w(displayName, "confirmed click failed: ${t.javaClass.simpleName}")
                        Toast.makeText(activity, I.HOST_FAILED(), Toast.LENGTH_LONG).show()
                    }
                } else Toast.makeText(activity, I.TARGET_CHANGED(), Toast.LENGTH_LONG).show()
            }
        }
        if (!shown) {
            pending.remove(activity)
            // 开启保护后，弹窗失败不能直接执行原操作。
            Toast.makeText(activity, I.UNAVAILABLE(), Toast.LENGTH_LONG).show()
        }
        return true
    }
}

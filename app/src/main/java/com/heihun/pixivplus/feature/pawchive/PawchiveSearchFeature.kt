package com.heihun.pixivplus.feature.pawchive

import android.app.Activity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.i18n.WorkText as W
import com.heihun.pixivplus.core.net.AuthorProfileFix
import com.heihun.pixivplus.core.translate.CaptionLinks
import com.heihun.pixivplus.core.util.DetailPagerResolver
import com.heihun.pixivplus.core.util.FeatureMenuOrder
import com.heihun.pixivplus.core.util.ForegroundActivityTracker
import com.heihun.pixivplus.core.util.MenuHooks
import com.heihun.pixivplus.core.util.ReflectUtil
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.feature.ConfigurableFeature
import com.heihun.pixivplus.ui.CaptionLinkifier
import com.heihun.pixivplus.ui.LinkNavigator
import com.heihun.pixivplus.ui.panel.ChoiceDialog
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** 从当前作者实体读取名称和简介，点击选择后才把关键词发往外部网站。 */
class PawchiveSearchFeature : ConfigurableFeature("pawchive_search", "Pawchive 作者搜索", ConfigKeys.PAWCHIVE_SEARCH_ENABLED) {
    private val fragments = WeakHashMap<Any, Unit>()
    private val pendingProfiles = WeakHashMap<Activity, Unit>()
    private companion object {
        const val ID_PAWCHIVE_SEARCH = 0x00f60001
        val ILLUST_ACTIVITIES = setOf(
            "jp.pxv.android.feature.illustviewer.detail.IllustDetailSingleActivity",
            "jp.pxv.android.feature.illustviewer.detail.IllustDetailPagerActivity"
        )
    }
    override fun hook(host: Host) {
        if (host.versionName != "6.192.1") return
        hookIllustMenu(host)
        val clazz = ReflectUtil.loadClass(host.classLoader,
            "jp.pxv.android.feature.userprofile.activity.UserProfileActivity") ?: return
        for (name in listOf("onCreateOptionsMenu", "onPrepareOptionsMenu")) {
            val method = ReflectUtil.findMethod(clazz, name, Menu::class.java) ?: continue
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (param.hasThrowable()) return
                    val menu = param.args[0] as? Menu ?: return
                    val item = menu.findItem(ID_PAWCHIVE_SEARCH) ?: menu.add(Menu.NONE, ID_PAWCHIVE_SEARCH, FeatureMenuOrder.PAWCHIVE_SEARCH, W.PAWCHIVE_SEARCH())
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

    override fun onConfigChanged(host: Host) { fragments.keys.toList().forEach(::addIllustMenu) }
    override fun onLanguageChanged(host: Host) { onConfigChanged(host) }

    private fun hookIllustMenu(host: Host) {
        val clazz = sequenceOf("a44", "defpackage.a44")
            .mapNotNull { ReflectUtil.loadClass(host.classLoader, it) }.firstOrNull() ?: return
        if (ReflectUtil.findField(clazz, "L")?.type?.name != "jp.pxv.android.domain.commonentity.PixivIllust") return
        val create = ReflectUtil.findMethod(clazz, "onViewCreated", View::class.java, android.os.Bundle::class.java) ?: return
        val callback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (param.hasThrowable()) return
                fragments[param.thisObject] = Unit
                addIllustMenu(param.thisObject)
            }
        }
        XposedBridge.hookMethod(create, callback)
        ReflectUtil.findMethod(clazz, "B")?.let { XposedBridge.hookMethod(it, callback) }
    }

    private fun addIllustMenu(fragment: Any) {
        val root = ReflectUtil.invoke(fragment, ReflectUtil.findMethod(fragment.javaClass, "getView")) as? View ?: return
        val activity = DetailPagerResolver.activityOf(root.context) ?: return
        if (activity.javaClass.name !in ILLUST_ACTIVITIES) return
        val toolbar = ReflectUtil.readField(ReflectUtil.readField(fragment, "I"), "o") as? View ?: return
        val menu = MenuHooks.readMenu(toolbar) ?: return
        MenuHooks.ensureItem(menu, ID_PAWCHIVE_SEARCH, FeatureMenuOrder.PAWCHIVE_SEARCH, W.PAWCHIVE_SEARCH())
        val ref = WeakReference(fragment)
        menu.findItem(ID_PAWCHIVE_SEARCH)?.apply {
            isVisible = isEnabled(ConfigStoreRegistry.store)
            setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
            setOnMenuItemClickListener {
                val page = ref.get()
                val work = page?.let { currentIllust(it, activity) }
                val user = work?.let { ReflectUtil.readField(it, "user") }
                val workId = work?.let { ReflectUtil.readField(it, "id") as? Long }
                if (isEnabled(ConfigStoreRegistry.store) && page != null && workId != null && user != null) {
                    val captionSources = listOfNotNull(ReflectUtil.readField(work, "caption") as? String) +
                        renderedCaptionSources(page, workId)
                    show(activity, user, captionSources) {
                        ref.get()?.let { currentIllust(it, activity) }
                            ?.takeIf { ReflectUtil.readField(it, "id") == workId }
                            ?.let { ReflectUtil.readField(it, "user") }
                    }
                } else if (isEnabled(ConfigStoreRegistry.store)) {
                    Toast.makeText(activity, W.PAWCHIVE_USER_UNAVAILABLE(), Toast.LENGTH_LONG).show()
                }
                true
            }
        }
    }

    private fun renderedCaptionSources(fragment: Any, workId: Long): List<String> {
        val root = ReflectUtil.invoke(fragment, ReflectUtil.findMethod(fragment.javaClass, "getView")) as? View ?: return emptyList()
        val result = ArrayList<String>()
        fun collect(view: View) {
            if (view.javaClass.name == "jp.pxv.android.feature.component.androidview.DetailCaptionAndTagsView") {
                val entity = ReflectUtil.readField(view, "f")
                if (entity?.javaClass?.name != "jp.pxv.android.domain.commonentity.PixivIllust" ||
                    !PawchiveSearchPolicy.isCurrentIllust(workId, ReflectUtil.readField(entity, "id") as? Long,
                        view.isAttachedToWindow && view.isShown)) return
                val id = view.resources.getIdentifier("caption_text_view", "id", Host.PACKAGE)
                val text = (if (id != 0) view.findViewById<TextView>(id) else null)
                    ?: ReflectUtil.readField(ReflectUtil.readField(view, "e"), "e") as? TextView ?: return
                result.addAll(CaptionLinkifier.currentSources(text))
                return
            }
            if (view is ViewGroup) for (index in 0 until view.childCount) collect(view.getChildAt(index))
        }
        collect(root)
        return result
    }

    private fun currentIllust(fragment: Any, activity: Activity): Any? {
        val work = ReflectUtil.readField(fragment, "L") ?: return null
        if (work.javaClass.name != "jp.pxv.android.domain.commonentity.PixivIllust") return null
        val id = ReflectUtil.readField(work, "id") as? Long ?: return null
        val root = ReflectUtil.invoke(fragment, ReflectUtil.findMethod(fragment.javaClass, "getView")) as? View ?: return null
        val visible = ReflectUtil.invoke(fragment, ReflectUtil.findMethod(fragment.javaClass, "getUserVisibleHint")) == true
        return work.takeIf { PawchiveSearchPolicy.isCurrentIllust(id, DetailPagerResolver.currentIllustId(activity),
            visible && root.isAttachedToWindow && root.isShown && ForegroundActivityTracker.isResumed(activity)) }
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
        val id = ReflectUtil.readField(user, "id") as? Long ?: return
        if (pendingProfiles.containsKey(activity)) return
        pendingProfiles[activity] = Unit
        Toast.makeText(activity, W.PAWCHIVE_PROFILE_LOADING(), Toast.LENGTH_SHORT).show()
        val ref = WeakReference(activity)
        // The restored Compose header uses a temporary user copy; the StateFlow comment remains empty.
        // Reuse the same UID-validated web payload/cache, independent of the profile display switch.
        AuthorProfileFix.load(id) { content ->
            val page = ref.get() ?: return@load
            pendingProfiles.remove(page)
            if (page.isFinishing || page.isDestroyed || !ForegroundActivityTracker.isResumed(page) ||
                !isEnabled(ConfigStoreRegistry.store)) return@load
            val current = currentUser(page)?.takeIf { ReflectUtil.readField(it, "id") == id } ?: return@load
            if (content == null) Toast.makeText(page, W.PAWCHIVE_PROFILE_UNAVAILABLE(), Toast.LENGTH_LONG).show()
            show(page, current, listOfNotNull(content?.bio, content?.bioHtml)) { currentUser(page) }
        }
    }

    private fun show(activity: Activity, user: Any, captionSources: List<String>, current: () -> Any?) {
        if (user.javaClass.name != "jp.pxv.android.domain.commonentity.PixivUser") return
        val id = ReflectUtil.readField(user, "id")
        val name = ReflectUtil.readField(user, "name") as? String
        val sources = listOfNotNull(ReflectUtil.readField(user, "comment") as? String) + captionSources
        fun valid() = isEnabled(ConfigStoreRegistry.store) && ForegroundActivityTracker.isResumed(activity) &&
            id is Long && id > 0 && ReflectUtil.readField(current(), "id") == id
        data class Choice(val label: String, val query: String, val service: PawchiveSearchPolicy.Service)
        val choices = ArrayList<Choice>()
        var hasRegistration = false
        for (service in PawchiveSearchPolicy.Service.entries) {
            PawchiveSearchPolicy.usernameQuery(name, service)?.let { username ->
                choices.add(Choice("${service.label} · ${W.PAWCHIVE_BY_USERNAME(username)}", username, service))
            }
            val names = PawchiveSearchPolicy.registrationNamesFromSources(sources, service)
            if (names.isNotEmpty()) hasRegistration = true
            for (registration in names) choices.add(Choice(
                if (service == PawchiveSearchPolicy.Service.FANBOX) W.PAWCHIVE_BY_REGISTRATION(registration)
                else W.PAWCHIVE_BY_PATREON_REGISTRATION(registration), registration, service))
        }
        if (choices.isEmpty()) {
            Toast.makeText(activity, W.PAWCHIVE_USER_UNAVAILABLE(), Toast.LENGTH_LONG).show()
            return
        }
        val hint = W.PAWCHIVE_SEARCH_HINT() + if (!hasRegistration) "\n" + W.PAWCHIVE_NO_FANBOX() else ""
        val selected = AtomicBoolean(false)
        ChoiceDialog.show(activity, W.PAWCHIVE_SEARCH(), choices.map { it.label }, -1, subtitle = hint) { index ->
            if (!valid() || !selected.compareAndSet(false, true)) return@show
            val choice = choices.getOrNull(index) ?: return@show
            val url = PawchiveSearchPolicy.searchUrl(choice.query, choice.service) ?: return@show
            CaptionLinks.fromUrl(url, 0, url.length)?.let { LinkNavigator.dispatch(activity, it, isCurrent = ::valid) }
        }
    }
}

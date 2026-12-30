package com.heihun.pixivplus.feature.authorprofile

import android.widget.TextView
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.net.AuthorProfileContent
import com.heihun.pixivplus.core.util.DetailPagerResolver
import com.heihun.pixivplus.core.util.ReflectUtil
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.ui.CaptionLinkifier
import de.robv.android.xposed.XC_MethodHook
import com.heihun.pixivplus.feature.DiagnosticHookBridge as XposedBridge
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/** Version-specific native TextView updater, restricted to the matching author's restored bio. */
internal class AuthorProfileBioLinks(private val profileEnabled: () -> Boolean) {
    private data class Binding(val authorId: Long, val source: String)
    private data class Source(val bio: String, val html: String)
    private val targets = WeakHashMap<TextView, Binding>()
    private val targetLock = Any()
    private val sources = ConcurrentHashMap<Long, Source>()

    fun install(host: Host) {
        val profile = AuthorProfileHostContract.forHost(host.versionName, host.versionCode) ?: return
        val updater = sequenceOf(profile.bioUpdater, "defpackage.${profile.bioUpdater}")
            .mapNotNull { ReflectUtil.loadClass(host.classLoader, it) }.firstOrNull() ?: run {
            ModuleLog.w(TAG, "native biography text updater not found")
            return
        }
        if (ReflectUtil.findField(updater, "a")?.type?.name != profile.bioVariantType ||
            ReflectUtil.findField(updater, "b")?.type != String::class.java ||
            ReflectUtil.findField(updater, "c")?.type != Int::class.javaPrimitiveType) return
        val invoke = ReflectUtil.findMethod(updater, "invoke", Any::class.java) ?: return
        XposedBridge.hookMethod(invoke, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (param.hasThrowable() || !profile.isBioVariant(ReflectUtil.readField(param.thisObject, "a"))) return
                val view = param.args.firstOrNull() as? TextView ?: return
                val source = ReflectUtil.readField(param.thisObject, "b") as? String ?: return
                try {
                    val activity = DetailPagerResolver.activityOf(view.context) ?: return
                    val id = activity.intent?.getLongExtra("USER_ID", -1L) ?: return
                    val matchesProfileBio = sources[id]?.bio == source &&
                        AuthorProfileBioLinkPolicy.matchesBinding(activity.javaClass.name, id, id,
                            source, view.text.toString())
                    if (!matchesProfileBio) {
                        val wasTracked = synchronized(targetLock) { targets.remove(view) != null }
                        if (wasTracked) CaptionLinkifier.apply(view, enabled = false)
                        return
                    }
                    val binding = Binding(id, source)
                    synchronized(targetLock) { targets[view] = binding }
                    apply(view, binding)
                } catch (t: Throwable) {
                    ModuleLog.w(TAG, "native biography link update failed (${t.javaClass.simpleName})", t)
                }
            }
        })
        ModuleLog.i(TAG, "native biography TextView link hook installed")
    }

    fun update(authorId: Long, content: AuthorProfileContent) {
        if (sources.size >= 500 && !sources.containsKey(authorId)) sources.clear()
        sources[authorId] = Source(content.bio, content.bioHtml)
        refresh(authorId)
    }

    fun refresh(authorId: Long? = null) {
        val snapshot = synchronized(targetLock) { targets.entries.map { it.key to it.value } }
        for ((view, binding) in snapshot) {
            if (authorId != null && binding.authorId != authorId) continue
            view.post {
                if (synchronized(targetLock) { targets[view] === binding }) apply(view, binding)
            }
        }
    }

    private fun matches(view: TextView, binding: Binding): Boolean {
        val activity = DetailPagerResolver.activityOf(view.context) ?: return false
        if (activity.isFinishing || activity.isDestroyed) return false
        val id = activity.intent?.getLongExtra("USER_ID", -1L) ?: return false
        return synchronized(targetLock) { targets[view] === binding } && AuthorProfileBioLinkPolicy.matchesBinding(
            activity.javaClass.name, binding.authorId, id, binding.source, view.text.toString())
    }

    private fun canOpen(view: TextView, binding: Binding): Boolean =
        AuthorProfileBioLinkPolicy.canOpen(profileEnabled(),
            ConfigStoreRegistry.store.get(ConfigKeys.CAPTION_LINKS_ENABLED), matches(view, binding))

    private fun apply(view: TextView, binding: Binding) {
        val source = sources[binding.authorId] ?: return
        if (source.bio != binding.source) return
        val html = AuthorProfileBioLinkPolicy.matchingHtml(binding.source, source.bio, source.html)
        val ref = WeakReference(view)
        CaptionLinkifier.apply(view, sourceHtml = html, enabled = canOpen(view, binding),
            canOpen = {
                val current = ref.get()
                current != null && current.isAttachedToWindow && canOpen(current, binding)
            })
    }

    private companion object {
        const val TAG = "AuthorProfileBioLinks"
    }
}

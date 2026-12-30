package com.heihun.pixivplus.feature.caption

import android.view.View
import android.widget.TextView
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.util.ReflectUtil
import com.heihun.pixivplus.core.util.DetailContentHostContract
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.feature.ConfigurableFeature
import com.heihun.pixivplus.ui.CaptionLinkifier
import de.robv.android.xposed.XC_MethodHook
import com.heihun.pixivplus.feature.DiagnosticHookBridge as XposedBridge
import java.util.WeakHashMap
import java.lang.ref.WeakReference

class CaptionLinksFeature : ConfigurableFeature("caption_links", "简介链接点击", ConfigKeys.CAPTION_LINKS_ENABLED) {
    private class Source(entity: Any, val id: Long, rendered: CharSequence, val html: String) {
        val entity = WeakReference(entity)
        var rendered = WeakReference(rendered)
    }
    private val captions = WeakHashMap<TextView, Source>()
    private var contract: DetailContentHostContract? = null

    override fun hook(host: Host) {
        val mapping = DetailContentHostContract.forHost(host.versionName, host.versionCode) ?: return
        if (!mapping.verify(host.classLoader)) return com.heihun.pixivplus.feature.HookDiagnostics.missing("Caption link content contract verification failed")
        contract = mapping
        val clazz = ReflectUtil.loadClass(host.classLoader,
            "jp.pxv.android.feature.component.androidview.DetailCaptionAndTagsView") ?: return
        val parameters = if (mapping.profile.caption.renderHasTranslationFlag)
            arrayOf(String::class.java, Boolean::class.javaPrimitiveType!!) else arrayOf(String::class.java)
        val render = ReflectUtil.findMethod(clazz, mapping.profile.caption.render, *parameters)
            ?.takeIf { it.returnType == Void.TYPE } ?: return
        XposedBridge.hookMethod(render, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (param.hasThrowable()) return
                try {
                    val html = param.args[0] as? String ?: return
                    val view = param.thisObject as? View ?: return
                    val target = mapping.captionText(view) as? TextView ?: return
                    captions.remove(target)
                    val entity = mapping.captionEntity(view) ?: return
                    val id = mapping.workId(entity) ?: return
                    if (html.isBlank() || html.length > 128 * 1024 || target.text.isNullOrBlank()) return
                    apply(view, target, Source(entity, id, target.text, html))
                } catch (t: Exception) {
                    ModuleLog.w(displayName, "could not enhance rendered caption: ${t.javaClass.simpleName}", t)
                }
            }
        })
        ModuleLog.i(displayName, "${host.versionName} exact caption link render hook installed")
        com.heihun.pixivplus.feature.HookDiagnostics.installed()
    }

    private val owners = WeakHashMap<TextView, WeakReference<View>>()

    private fun apply(owner: View, text: TextView, source: Source) {
        val mapping = contract ?: return
        val entity = source.entity.get() ?: return
        val bound = mapping.captionEntity(owner)
        if (!CaptionLinkTargetPolicy.matches(entity, source.id, source.rendered.get(), bound,
                mapping.workId(bound), text.text)) return
        val ownerRef = WeakReference(owner)
        val textRef = WeakReference(text)
        CaptionLinkifier.apply(text, source.html, isEnabled(ConfigStoreRegistry.store), canOpen = {
            val current = ownerRef.get()?.let(mapping::captionEntity)
            CaptionLinkTargetPolicy.matches(source.entity.get(), source.id, source.rendered.get(), current,
                mapping.workId(current), textRef.get()?.text)
        })
        source.rendered = WeakReference(text.text)
        captions[text] = source
        owners[text] = ownerRef
    }

    override fun onConfigChanged(host: Host) {
        for ((view, source) in captions.toMap()) view.post {
            if (captions[view] === source) owners[view]?.get()?.let { apply(it, view, source) }
        }
    }
}

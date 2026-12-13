package com.heihun.pixivplus.feature.caption

import android.text.Editable
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.config.CaptionPreviewLines
import com.heihun.pixivplus.core.i18n.WorkText as W
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.util.ReflectUtil
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.feature.ConfigurableFeature
import com.heihun.pixivplus.ui.UiKit
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** 只限制简介控件的显示行数，不截断文本、不替换链接 span 或选择行为。 */
class CaptionCollapseFeature : ConfigurableFeature(
    "caption_collapse", "插画简介收起", ConfigKeys.CAPTION_COLLAPSE_ENABLED
) {
    private class Entry(text: TextView) {
        val text = WeakReference(text)
        var action = WeakReference<TextView>(null)
        val policy = CaptionCollapsePolicy.State()
        val originalMaxLines = text.maxLines
        val originalEllipsize = text.ellipsize
        var limited = false
        var queued = false
    }

    private val entries = WeakHashMap<View, Entry>()

    override fun hook(host: Host) {
        if (host.versionName != "6.192.1") return
        val clazz = ReflectUtil.loadClass(host.classLoader,
            "jp.pxv.android.feature.component.androidview.DetailCaptionAndTagsView") ?: return
        val callback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (param.hasThrowable()) return
                val owner = param.thisObject as? View ?: return
                try { track(owner) } catch (t: Exception) {
                    ModuleLog.w(displayName, "caption collapse binding failed", t)
                }
            }
        }
        ReflectUtil.findMethod(clazz, "c", String::class.java)?.let { XposedBridge.hookMethod(it, callback) }
        for (name in listOf("setIllust", "setNovel")) {
            clazz.declaredMethods.filter { it.name == name && it.parameterCount == 1 }
                .forEach { XposedBridge.hookMethod(it, callback) }
        }
        ModuleLog.i(displayName, "caption collapse render/binding hooks installed")
    }

    private fun track(owner: View) {
        if (!isIllust(owner) && !entries.containsKey(owner)) return
        val entry = entries[owner] ?: run {
            val id = owner.resources.getIdentifier("caption_text_view", "id", Host.PACKAGE)
            val text = (if (id != 0) owner.findViewById<TextView>(id) else null)
                ?: ReflectUtil.readField(ReflectUtil.readField(owner, "e"), "e") as? TextView ?: return
            val created = Entry(text)
            entries[owner] = created
            val ref = WeakReference(owner)
            text.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) { }
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { }
                override fun afterTextChanged(s: Editable?) { ref.get()?.let { schedule(it, created) } }
            })
            text.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
                if (r - l != oldR - oldL || b - t != oldB - oldT) ref.get()?.let { schedule(it, created) }
            }
            text.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) { ref.get()?.let { schedule(it, created) } }
                override fun onViewDetachedFromWindow(v: View) { }
            })
            created
        }
        schedule(owner, entry)
    }

    private fun isIllust(owner: View) = ReflectUtil.readField(owner, "f")?.javaClass?.name ==
        "jp.pxv.android.domain.commonentity.PixivIllust"

    private fun schedule(owner: View, entry: Entry) {
        if (entry.queued) return
        entry.queued = true
        val ref = WeakReference(owner)
        owner.post {
            entry.queued = false
            ref.get()?.let { page ->
                if (entries[page] !== entry) return@let
                try { update(page, entry) } catch (t: Exception) {
                    restore(entry)
                    ModuleLog.w(displayName, "caption collapse layout failed", t)
                }
            }
        }
    }

    private fun update(owner: View, entry: Entry) {
        val text = entry.text.get() ?: return
        val enabled = isEnabled(ConfigStoreRegistry.store)
        val illust = isIllust(owner)
        val entity = ReflectUtil.readField(owner, "f")
        val id = ReflectUtil.readField(entity, "id") as? Long
        entry.policy.bind(id, text.text.toString())
        if (!enabled || !illust) {
            entry.policy.collapse()
            restore(entry)
            return
        }
        val width = text.width - text.compoundPaddingLeft - text.compoundPaddingRight
        if (width <= 0 || !text.isAttachedToWindow) return
        // maxLines 后 TextView.layout 可能只包含预览，按当前真实宽度测量完整文本。
        val full = StaticLayout.Builder.obtain(text.text, 0, text.text.length, text.paint, width)
            .setIncludePad(text.includeFontPadding)
            .setLineSpacing(text.lineSpacingExtra, text.lineSpacingMultiplier)
            .setBreakStrategy(text.breakStrategy)
            .setHyphenationFrequency(text.hyphenationFrequency)
            .setTextDirection(if (text.layoutDirection == View.LAYOUT_DIRECTION_RTL)
                TextDirectionHeuristics.FIRSTSTRONG_RTL else TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .build()
        val previewLines = CaptionPreviewLines.resolve(ConfigStoreRegistry.store.get(ConfigKeys.CAPTION_COLLAPSE_LINES))
        if (!CaptionCollapsePolicy.canCollapse(enabled, illust, full.lineCount, previewLines)) {
            entry.policy.collapse()
            restore(entry)
            return
        }
        val action = entry.action.get() ?: createAction(owner, text, entry) ?: return
        positionAction(text, action)
        action.visibility = View.VISIBLE
        action.text = if (entry.policy.expanded) W.CAPTION_COLLAPSE() else W.CAPTION_EXPAND()
        val lines = if (entry.policy.expanded) Int.MAX_VALUE else previewLines
        if (text.maxLines != lines) text.maxLines = lines
        val ellipsize = if (entry.policy.expanded) entry.originalEllipsize else TextUtils.TruncateAt.END
        if (text.ellipsize != ellipsize) text.ellipsize = ellipsize
        entry.limited = true
    }

    private fun createAction(owner: View, text: TextView, entry: Entry): TextView? {
        val parent = text.parent as? LinearLayout ?: return null
        if (parent.orientation != LinearLayout.VERTICAL) return null
        val ref = WeakReference(owner)
        val action = TextView(text.context).apply {
            textSize = 14f
            setTextColor(text.linkTextColors)
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            minHeight = UiKit.dp(context, 48)
            setPadding(UiKit.dp(context, 8), 0, UiKit.dp(context, 8), 0)
            isClickable = true
            isFocusable = true
            val attrs = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
            try { background = attrs.getDrawable(0) } finally { attrs.recycle() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = UiKit.dp(context, 16)
                marginEnd = UiKit.dp(context, 16)
            }
            setOnClickListener {
                val page = ref.get() ?: return@setOnClickListener
                val currentText = entry.text.get() ?: return@setOnClickListener
                entry.policy.bind(ReflectUtil.readField(ReflectUtil.readField(page, "f"), "id") as? Long,
                    currentText.text.toString())
                if (!isEnabled(ConfigStoreRegistry.store) || !isIllust(page)) {
                    restore(entry)
                    return@setOnClickListener
                }
                entry.policy.toggle()
                if (!entry.policy.expanded) currentText.scrollTo(0, 0)
                update(page, entry)
            }
        }
        parent.addView(action, CaptionCollapsePolicy.actionIndex(parent.indexOfChild(text), -1,
            ConfigStoreRegistry.store.get(ConfigKeys.CAPTION_COLLAPSE_POSITION)))
        entry.action = WeakReference(action)
        return action
    }

    private fun positionAction(text: TextView, action: TextView) {
        val parent = text.parent as? LinearLayout ?: return
        if (parent.orientation != LinearLayout.VERTICAL || action.parent !== parent) return
        val oldIndex = parent.indexOfChild(action)
        val target = CaptionCollapsePolicy.actionIndex(parent.indexOfChild(text), oldIndex,
            ConfigStoreRegistry.store.get(ConfigKeys.CAPTION_COLLAPSE_POSITION))
        if (oldIndex == target) return
        parent.removeView(action)
        parent.addView(action, target)
    }

    private fun restore(entry: Entry) {
        entry.action.get()?.visibility = View.GONE
        if (!entry.limited) return
        entry.text.get()?.let {
            it.maxLines = entry.originalMaxLines
            it.ellipsize = entry.originalEllipsize
        }
        entry.limited = false
    }

    override fun onConfigChanged(host: Host) { entries.toMap().forEach { (owner, entry) -> schedule(owner, entry) } }
    override fun onLanguageChanged(host: Host) { onConfigChanged(host) }
}

package com.heihun.pixivplus.feature.badge

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.adapt.HostUiContract
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.util.ReflectUtil
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.feature.ConfigurableFeature
import com.heihun.pixivplus.ui.UiKit
import de.robv.android.xposed.XC_MethodHook
import com.heihun.pixivplus.feature.DiagnosticHookBridge as XposedBridge
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** 在插画缩略图叠加 WEB 风格 R-18/R-18G/AI 角标；角标位于宿主遮罩下层。 */
class IllustBadgeFeature : ConfigurableFeature("illust_badge", "插画角标", ConfigKeys.ILLUST_BADGE_ENABLED) {

    private class Entry {
        var xRestrict = 0
        var illustAiType = 0
        var badge: WeakReference<LinearLayout>? = null
        var seriesPlacement: SeriesMarkPlacement? = null
    }

    private class Slot(val parent: ViewGroup, val seriesMark: View?, val covered: Boolean)

    private val entries = WeakHashMap<View, Entry>()
    private var contract: HostUiContract? = null
    private var customPosition = false

    override fun hook(host: Host) {
        val profile = HostUiContract.forHost(host.versionName, host.versionCode)
            ?: return com.heihun.pixivplus.feature.HookDiagnostics.missing("No exact badge host contract")
        val illustClass = ReflectUtil.loadClass(host.classLoader, profile.illustClass)
            ?: return com.heihun.pixivplus.feature.HookDiagnostics.missing("Illustration model class missing")
        if (listOf(profile.restrictionField, profile.aiField).any {
                ReflectUtil.findField(illustClass, it)?.type != Int::class.javaPrimitiveType })
            return com.heihun.pixivplus.feature.HookDiagnostics.missing("Illustration badge model fields do not match contract")
        contract = profile
        customPosition = host.versionName == "6.208.0" && host.versionCode == 71335L
        val thumbnailClass = ReflectUtil.loadClass(host.classLoader,
            "jp.pxv.android.feature.commonlist.view.ThumbnailView")
        val bind = thumbnailClass?.let {
            ReflectUtil.findMethod(it, "d", illustClass, Boolean::class.javaPrimitiveType!!, Int::class.javaObjectType)
        }
        if (bind == null || bind.returnType != Void.TYPE) {
            ModuleLog.w(displayName, "thumbnail bind method not found")
        } else {
            XposedBridge.hookMethod(bind, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (param.hasThrowable()) return
                    val view = param.thisObject as? View ?: return
                    val entity = param.args?.getOrNull(0) ?: return
                    observe(view, entity)
                }
            })
            ModuleLog.i(displayName, "thumbnail badge hook installed")
        }
        com.heihun.pixivplus.feature.HookDiagnostics.requireHooks("Ranking card") { hookRankingCard(host) }
        com.heihun.pixivplus.feature.HookDiagnostics.installed()
    }

    private fun hookRankingCard(host: Host) {
        val profile = contract ?: return
        val holder = ReflectUtil.loadClass(host.classLoader, profile.rankingHolder) ?: run {
            ModuleLog.w(displayName, "ranking badge holder not found")
            return
        }
        if (ReflectUtil.findField(holder, "c")?.type?.name != RANKING_CARD_CLASS ||
            ReflectUtil.findField(holder, "d")?.type?.name != profile.illustClass) return
        val callback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (param.hasThrowable()) return
                val instance = param.thisObject ?: return
                val view = ReflectUtil.readField(instance, "c") as? View ?: return
                val entity = ReflectUtil.readField(instance, "d") ?: return
                observe(view, entity)
            }
        }
        var installed = 0
        for (constructor in holder.declaredConstructors) {
            try {
                XposedBridge.hookMethod(constructor, callback)
                installed++
            } catch (t: Throwable) {
                ModuleLog.w(displayName, "ranking card constructor hook failed", t)
            }
        }
        for (method in holder.declaredMethods) {
            if (method.name != "a" || method.parameterCount != 0 || method.returnType != Void.TYPE) continue
            try {
                XposedBridge.hookMethod(method, callback)
                installed++
            } catch (t: Throwable) {
                ModuleLog.w(displayName, "ranking card bind hook failed", t)
            }
        }
        if (installed > 0) ModuleLog.i(displayName, "ranking badge hooks installed ($installed)")
    }

    private fun observe(view: View, entity: Any) {
        try {
            val profile = contract ?: return
            if (entity.javaClass.name != profile.illustClass) return
            val entry = entries.getOrPut(view) { Entry() }
            entry.xRestrict = (ReflectUtil.readField(entity, profile.restrictionField) as? Int) ?: 0
            entry.illustAiType = (ReflectUtil.readField(entity, profile.aiField) as? Int) ?: 0
            render(view, entry)
        } catch (t: Throwable) {
            ModuleLog.w(displayName, "illust badge update failed", t)
        }
    }

    override fun onConfigChanged(host: Host) {
        for ((view, entry) in entries.toMap()) {
            try {
                render(view, entry)
            } catch (t: Throwable) {
                ModuleLog.w(displayName, "illust badge refresh failed", t)
            }
        }
    }

    private fun render(view: View, entry: Entry) {
        val enabled = try {
            isEnabled(ConfigStoreRegistry.store)
        } catch (_: Throwable) {
            false
        }
        val restricted = IllustBadgePolicy.restrictedLabel(entry.xRestrict)
        val ai = IllustBadgePolicy.isAiGenerated(entry.illustAiType)
        if (!enabled || (restricted == null && !ai)) {
            entry.badge?.get()?.visibility = View.GONE
            restoreSeries(entry)
            return
        }
        val slot = resolveSlot(view)
        if (slot == null || slot.covered) {
            entry.badge?.get()?.visibility = View.GONE
            restoreSeries(entry)
            return
        }
        val context = view.context ?: return
        var badge = entry.badge?.get()
        if (badge == null) {
            badge = createBadge(context)
            entry.badge = WeakReference(badge)
        }
        if (badge.parent !== slot.parent) {
            (badge.parent as? ViewGroup)?.removeView(badge)
            slot.parent.addView(badge)
        }
        val restrictedView = badge.getChildAt(0) as? TextView
        val aiView = badge.getChildAt(1) as? TextView
        restrictedView?.let {
            it.text = restricted ?: ""
            it.visibility = if (restricted != null) View.VISIBLE else View.GONE
            if (restricted != null) it.background = badgeBackground(context, COLOR_RESTRICTED)
        }
        aiView?.let {
            it.text = IllustBadgePolicy.LABEL_AI
            it.visibility = if (ai) View.VISIBLE else View.GONE
            if (ai) it.background = badgeBackground(context, COLOR_AI)
        }
        if (customPosition) applyCorner(badge, slot, entry)
        else applyPosition(badge, slot.parent, slot.seriesMark)
        badge.visibility = View.VISIBLE
    }

    private fun restoreSeries(entry: Entry) {
        entry.seriesPlacement?.restore()
        entry.seriesPlacement = null
    }

    private fun applyCorner(badge: LinearLayout, slot: Slot, entry: Entry) {
        val bottom = ConfigStoreRegistry.store.get(ConfigKeys.ILLUST_BADGE_POSITION) == "bottom"
        val mark = slot.seriesMark?.takeIf { it.parent === slot.parent }
        if (bottom || mark == null || (slot.parent !is RelativeLayout && slot.parent !is FrameLayout)) {
            restoreSeries(entry)
        } else {
            if (entry.seriesPlacement?.owns(mark) != true) {
                restoreSeries(entry)
                entry.seriesPlacement = SeriesMarkPlacement.capture(mark)
            }
            entry.seriesPlacement?.bottomLeft()
        }
        val margin = UiKit.dp(badge.context, 4)
        when (slot.parent) {
            is RelativeLayout -> badge.layoutParams = RelativeLayout.LayoutParams(-2, -2).apply {
                addRule(RelativeLayout.ALIGN_PARENT_LEFT)
                addRule(if (bottom) RelativeLayout.ALIGN_PARENT_BOTTOM else RelativeLayout.ALIGN_PARENT_TOP)
                leftMargin = margin
                if (bottom) bottomMargin = margin else topMargin = margin
            }
            is FrameLayout -> badge.layoutParams = FrameLayout.LayoutParams(-2, -2).apply {
                gravity = (if (bottom) Gravity.BOTTOM else Gravity.TOP) or Gravity.LEFT
                leftMargin = margin
                if (bottom) bottomMargin = margin else topMargin = margin
            }
            else -> applyPosition(badge, slot.parent, slot.seriesMark)
        }
    }

    private fun resolveSlot(view: View): Slot? = when (view.javaClass.name) {
        THUMBNAIL_CLASS -> {
            val binding = ReflectUtil.readField(view, "f") ?: return null
            val root = ReflectUtil.readField(binding, "b") as? ViewGroup ?: return null
            Slot(root, ReflectUtil.readField(binding, "h") as? View, isCovered(view))
        }
        RANKING_CARD_CLASS -> {
            val binding = ReflectUtil.readField(view, "f") ?: return null
            val image = ReflectUtil.readField(binding, "e") as? View ?: return null
            val parent = image.parent as? ViewGroup ?: return null
            Slot(parent, ReflectUtil.readField(binding, "d") as? View, isCovered(view))
        }
        else -> null
    }

    private fun isCovered(view: View): Boolean {
        // Unknown hierarchy is not permission to draw above the host's privacy covers.
        if (view.javaClass.superclass?.name != contract?.coverBase) return true
        for (name in COVER_FIELDS) {
            val cover = ReflectUtil.readField(view, name) as? View ?: return true
            if (cover.visibility == View.VISIBLE) return true
        }
        return false
    }

    private fun createBadge(context: Context): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            isClickable = false
            isFocusable = false
        }
        val restricted = createLabel(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = UiKit.dp(context, 2) }
        }
        val ai = createLabel(context)
        row.addView(restricted)
        row.addView(ai)
        return row
    }

    private fun createLabel(context: Context): TextView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.WHITE)
        includeFontPadding = false
        gravity = Gravity.CENTER
        maxLines = 1
        setPadding(UiKit.dp(context, 4), UiKit.dp(context, 2), UiKit.dp(context, 4), UiKit.dp(context, 2))
    }

    private fun badgeBackground(context: Context, color: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = UiKit.dp(context, 2).toFloat()
            setColor(color)
        }

    private fun applyPosition(badge: LinearLayout, parent: ViewGroup, seriesMark: View?) {
        val context = badge.context
        val margin = UiKit.dp(context, 4)
        val seriesOffset = if (seriesMark != null && seriesMark.visibility == View.VISIBLE) {
            (if (seriesMark.height > 0) seriesMark.height else UiKit.dp(context, 52)) + UiKit.dp(context, 2)
        } else {
            0
        }
        when (parent) {
            is RelativeLayout -> {
                val params = badge.layoutParams as? RelativeLayout.LayoutParams
                    ?: RelativeLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                params.addRule(RelativeLayout.ALIGN_PARENT_TOP)
                params.addRule(RelativeLayout.ALIGN_PARENT_START)
                params.topMargin = margin + seriesOffset
                params.marginStart = margin
                badge.layoutParams = params
            }
            is FrameLayout -> {
                val params = badge.layoutParams as? FrameLayout.LayoutParams
                    ?: FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                params.gravity = Gravity.TOP or Gravity.START
                params.topMargin = margin + seriesOffset
                params.marginStart = margin
                badge.layoutParams = params
            }
            else -> {
                val params = badge.layoutParams as? ViewGroup.MarginLayoutParams
                    ?: ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                params.topMargin = margin + seriesOffset
                params.marginStart = margin
                badge.layoutParams = params
            }
        }
    }

    private companion object {
        const val THUMBNAIL_CLASS = "jp.pxv.android.feature.commonlist.view.ThumbnailView"
        const val RANKING_CARD_CLASS = "jp.pxv.android.feature.ranking.common.IllustCardItemView"
        val COVER_FIELDS = arrayOf("a", "b", "c")
        val COLOR_RESTRICTED = 0xFFD32F2F.toInt()
        val COLOR_AI = 0xFF1976D2.toInt()
    }
}

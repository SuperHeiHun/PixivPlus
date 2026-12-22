package com.heihun.pixivplus.ui.panel

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.i18n.SettingsText as S
import com.heihun.pixivplus.core.translate.TranslationProvider
import com.heihun.pixivplus.core.translate.Translator
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.ui.UiKit
import com.heihun.pixivplus.ui.theme.Md3

/** The existing target-language entry now contains provider segments and AI configuration. */
internal object TranslationSettingsDialog {
    fun show(activity: Activity, onChanged: () -> Unit) {
        val store = ConfigStoreRegistry.store
        val palette = UiKit.colors(activity)
        val dialog = UiKit.dialog(activity)
        val root = UiKit.dialogSurface(activity)
        root.addView(UiKit.dialogHeader(activity, S.TARGET_LABEL().removeSuffix(" ›"), null) {
            UiKit.dismissAnimated(dialog, root)
        })
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(activity, 16), 0, UiKit.dp(activity, 16), UiKit.dp(activity, 16))
        }
        content.addView(UiKit.cardSectionTitle(activity, S.TRANSLATE_PROVIDER()))
        val providers = listOf(TranslationProvider.GOOGLE to "Google", TranslationProvider.OPENAI_CHAT to "OpenAI")
        val segments = RadioGroup(activity).apply { orientation = RadioGroup.HORIZONTAL }
        val aiSettings = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        fun refreshSegments() {
            val selected = TranslationProvider.normalize(store.get(ConfigKeys.TRANSLATE_PROVIDER))
            providers.forEachIndexed { index, provider ->
                val button = segments.getChildAt(index) as RadioButton
                val active = selected == provider.first
                button.isChecked = active
                button.setTextColor(if (active) palette.onPrimaryContainer else palette.onSurfaceVariant)
                val shape = GradientDrawable().apply {
                    cornerRadius = UiKit.dp(activity, if (active) 28 else 8).toFloat()
                    setColor(if (active) palette.primaryContainer else palette.surfaceContainerHigh)
                }
                button.background = RippleDrawable(ColorStateList.valueOf(palette.outlineVariant), shape,
                    GradientDrawable().apply {
                        cornerRadius = shape.cornerRadius
                        setColor(Color.WHITE)
                    })
            }
        }
        providers.forEachIndexed { index, provider ->
            segments.addView(RadioButton(activity).apply {
                id = android.view.View.generateViewId()
                text = provider.second
                contentDescription = if (index == 0) S.TRANSLATE_PROVIDER_GOOGLE() else S.TRANSLATE_PROVIDER_OPENAI()
                buttonDrawable = null
                gravity = Gravity.CENTER
                typeface = Md3.medium
                textSize = 14f
                minimumHeight = UiKit.dp(activity, 48)
                setPadding(UiKit.dp(activity, 12), UiKit.dp(activity, 12), UiKit.dp(activity, 12), UiKit.dp(activity, 12))
                layoutParams = RadioGroup.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index > 0) marginStart = UiKit.dp(activity, 2)
                }
                setOnClickListener {
                    store.put(ConfigKeys.TRANSLATE_PROVIDER, provider.first)
                    refreshSegments()
                    SettingsPanelBuilder.renderAiTranslationSettings(activity, aiSettings,
                        provider.first == TranslationProvider.OPENAI_CHAT)
                    onChanged()
                }
            })
        }
        refreshSegments()
        content.addView(segments)
        content.addView(UiKit.cardSectionTitle(activity, S.TRANSLATE_TARGET()))
        val languages = RadioGroup(activity).apply { orientation = RadioGroup.VERTICAL }
        Translator.TARGETS.forEach { target ->
            languages.addView(RadioButton(activity).apply {
                id = android.view.View.generateViewId()
                text = target.label
                textSize = 16f
                typeface = Md3.regular
                setTextColor(palette.onSurface)
                buttonTintList = ColorStateList.valueOf(palette.primary)
                minimumHeight = UiKit.dp(activity, 48)
                isChecked = target.code == Translator.targetOf(store).code
                setOnClickListener {
                    store.put(ConfigKeys.TRANSLATE_TARGET, target.code)
                    onChanged()
                }
            })
        }
        content.addView(languages)
        SettingsPanelBuilder.renderAiTranslationSettings(activity, aiSettings,
            store.get(ConfigKeys.TRANSLATE_PROVIDER) == TranslationProvider.OPENAI_CHAT)
        content.addView(aiSettings)
        val maxHeightDp = (activity.resources.displayMetrics.heightPixels /
            activity.resources.displayMetrics.density * 0.65f).toInt().coerceAtMost(600)
        root.addView(UiKit.maxHeightScroll(activity, maxHeightDp).apply { addView(content) })
        dialog.setContentView(root)
        dialog.show()
        UiKit.applyDialogWidth(dialog, 0.92f, 520)
        UiKit.animateDialogIn(root)
    }
}

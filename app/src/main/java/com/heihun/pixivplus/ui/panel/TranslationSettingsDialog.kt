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

/** Two pages reuse the existing segmented controls and settings rows. */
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
        val pages = listOf(S.TRANSLATE_TARGET(), S.TRANSLATE_PROVIDER())
        var selectedPage = 0
        val segments = RadioGroup(activity).apply { orientation = RadioGroup.HORIZONTAL }
        val languages = RadioGroup(activity).apply { orientation = RadioGroup.VERTICAL }
        val providerPage = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val aiSettings = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        fun refreshSegments() {
            pages.forEachIndexed { index, _ ->
                val button = segments.getChildAt(index) as RadioButton
                val active = selectedPage == index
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
            languages.visibility = if (selectedPage == 0) android.view.View.VISIBLE else android.view.View.GONE
            providerPage.visibility = if (selectedPage == 1) android.view.View.VISIBLE else android.view.View.GONE
        }
        pages.forEachIndexed { index, title ->
            segments.addView(RadioButton(activity).apply {
                id = android.view.View.generateViewId()
                text = title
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
                    selectedPage = index
                    refreshSegments()
                }
            })
        }
        refreshSegments()
        content.addView(segments)
        if (Translator.supportsCustomTarget) {
            val editor = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            editor.addView(UiKit.paragraph(activity, S.TRANSLATE_CUSTOM_HINT()))
            val input = UiKit.inputField(activity, Translator.targetOf(store).code, "zh-HK / pt-BR", singleLine = true) { }
            editor.addView(input)
            editor.addView(UiKit.buttonRow(activity, S.TRANSLATE_CUSTOM_SAVE()) {
                val code = Translator.normalizeTargetCode(input.text.toString())
                if (code == null) {
                    input.error = S.TRANSLATE_CUSTOM_ERROR()
                } else {
                    input.error = null
                    store.put(ConfigKeys.TRANSLATE_TARGET, code)
                    languages.clearCheck()
                    Translator.TARGETS.indexOfFirst { it.code == code }.takeIf { it >= 0 }?.let {
                        languages.check(languages.getChildAt(it + 1).id)
                    }
                    input.setText(code)
                    android.widget.Toast.makeText(activity, S.TRANSLATE_CUSTOM_SAVED(code), android.widget.Toast.LENGTH_SHORT).show()
                    onChanged()
                }
            })
            languages.addView(editor)
        }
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
                    if (Translator.supportsCustomTarget) {
                        val editor = languages.getChildAt(0) as LinearLayout
                        (editor.getChildAt(1) as android.widget.EditText).apply {
                            error = null
                            setText(target.code)
                        }
                    }
                    onChanged()
                }
            })
        }
        content.addView(languages)
        val providers = RadioGroup(activity).apply { orientation = RadioGroup.VERTICAL }
        listOf(TranslationProvider.GOOGLE to S.TRANSLATE_PROVIDER_GOOGLE(),
            TranslationProvider.OPENAI_CHAT to S.TRANSLATE_PROVIDER_OPENAI()).forEach { (key, label) ->
            providers.addView(RadioButton(activity).apply {
                id = android.view.View.generateViewId()
                text = label
                textSize = 16f
                typeface = Md3.regular
                setTextColor(palette.onSurface)
                buttonTintList = ColorStateList.valueOf(palette.primary)
                minimumHeight = UiKit.dp(activity, 48)
                isChecked = TranslationProvider.normalize(store.get(ConfigKeys.TRANSLATE_PROVIDER)) == key
                setOnClickListener {
                    store.put(ConfigKeys.TRANSLATE_PROVIDER, key)
                    SettingsPanelBuilder.renderAiTranslationSettings(activity, aiSettings, key == TranslationProvider.OPENAI_CHAT)
                    onChanged()
                }
            })
        }
        providerPage.addView(providers)
        SettingsPanelBuilder.renderAiTranslationSettings(activity, aiSettings,
            store.get(ConfigKeys.TRANSLATE_PROVIDER) == TranslationProvider.OPENAI_CHAT)
        providerPage.addView(aiSettings)
        content.addView(providerPage)
        val maxHeightDp = (activity.resources.displayMetrics.heightPixels /
            activity.resources.displayMetrics.density * 0.65f).toInt().coerceAtMost(600)
        root.addView(UiKit.maxHeightScroll(activity, maxHeightDp).apply { addView(content) })
        dialog.setContentView(root)
        dialog.show()
        UiKit.applyDialogWidth(dialog, 0.92f, 520)
        UiKit.animateDialogIn(root)
    }
}

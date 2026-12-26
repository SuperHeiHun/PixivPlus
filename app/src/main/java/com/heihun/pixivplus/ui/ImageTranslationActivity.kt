package com.heihun.pixivplus.ui

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.view.WindowCompat
import com.heihun.pixivplus.core.i18n.SettingsText as S
import com.heihun.pixivplus.ui.panel.OcrSettingsDialog
import java.util.concurrent.atomic.AtomicBoolean

class ImageTranslationActivity : Activity() {
    private val cancel = AtomicBoolean()

    override fun onCreate(savedInstanceState: Bundle?) {
        val palette = UiKit.colors(this)
        setTheme(if (palette.isDark) android.R.style.Theme_DeviceDefault_NoActionBar else android.R.style.Theme_DeviceDefault_Light_NoActionBar)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, true)
        title = S.IMAGE_TRANSLATE_SETTINGS()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.surface)
            fitsSystemWindows = true
        }
        root.addView(UiKit.navigationHeader(this, title.toString(), "", { finish() }) { finish() })
        root.addView(UiKit.divider(this))
        val scroll = ScrollView(this)
        scroll.addView(OcrSettingsDialog.content(this, cancel))
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onDestroy() {
        cancel.set(true)
        super.onDestroy()
    }
}

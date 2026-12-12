package com.heihun.pixivplus.ui.panel

import android.app.Activity
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.i18n.SettingsText as S
import com.heihun.pixivplus.feature.ConfigStoreRegistry

/** 入口与互动确认一致；单选控件复用翻译目标语言弹窗，不修改收起开关。 */
internal object CaptionCollapsePositionPanel {
    fun show(activity: Activity, onChanged: () -> Unit) {
        val store = ConfigStoreRegistry.store
        val options = listOf("top" to S.CAPTION_COLLAPSE_TOP(), "bottom" to S.CAPTION_COLLAPSE_BOTTOM())
        val selected = options.indexOfFirst { it.first == store.get(ConfigKeys.CAPTION_COLLAPSE_POSITION) }
        ChoiceDialog.show(activity, S.CAPTION_COLLAPSE_POSITION(), options.map { it.second },
            if (selected >= 0) selected else 1, subtitle = S.CAPTION_COLLAPSE_POSITION_HINT()) { index ->
            store.put(ConfigKeys.CAPTION_COLLAPSE_POSITION, options[index].first)
            onChanged()
        }
    }
}

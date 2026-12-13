package com.heihun.pixivplus.feature.caption

import com.heihun.pixivplus.core.config.CaptionPreviewLines

internal object CaptionCollapsePolicy {
    const val PREVIEW_LINES = CaptionPreviewLines.DEFAULT

    /** 返回移除旧按钮后应插入的索引，未知配置保持原来的简介下方位置。 */
    fun actionIndex(textIndex: Int, oldActionIndex: Int, position: String): Int {
        val captionIndex = textIndex - if (oldActionIndex in 0 until textIndex) 1 else 0
        return captionIndex + if (position == "top") 0 else 1
    }

    fun canCollapse(enabled: Boolean, isIllust: Boolean, lineCount: Int, previewLines: Int = PREVIEW_LINES): Boolean {
        val limit = previewLines.takeIf { it in 1..CaptionPreviewLines.MAX } ?: PREVIEW_LINES
        return enabled && isIllust && lineCount > limit
    }

    class State {
        private var workId: Long? = null
        private var content: String? = null
        var expanded = false
            private set

        fun bind(id: Long?, text: String) {
            if (workId != id || content != text) expanded = false
            workId = id
            content = text
        }

        fun toggle() { expanded = !expanded }
        fun collapse() { expanded = false }
    }
}

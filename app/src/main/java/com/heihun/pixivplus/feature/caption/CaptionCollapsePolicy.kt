package com.heihun.pixivplus.feature.caption

internal object CaptionCollapsePolicy {
    const val PREVIEW_LINES = 5

    fun canCollapse(enabled: Boolean, isIllust: Boolean, lineCount: Int) =
        enabled && isIllust && lineCount > PREVIEW_LINES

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

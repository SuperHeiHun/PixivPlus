package com.heihun.pixivplus.feature.caption

/** Process-local diagnostic bounds; no text is retained by this policy. */
internal object CaptionTracePolicy {
    const val LIMIT = 180
    const val PARENT_LIMIT = 6

    fun canRecord(recorded: Int): Boolean = recorded in 0 until LIMIT
}

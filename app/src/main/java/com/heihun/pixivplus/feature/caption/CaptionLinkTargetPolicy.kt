package com.heihun.pixivplus.feature.caption

import com.heihun.pixivplus.core.util.DetailContentTarget

/** Same labels can point to different hrefs after a bind or translation toggle. */
internal object CaptionLinkTargetPolicy {
    fun matches(entity: Any?, id: Long, rendered: CharSequence?, current: Any?, currentId: Long?,
        currentText: CharSequence?): Boolean = entity != null && rendered != null &&
        DetailContentTarget(entity, id).matches(current, currentId) && rendered === currentText
}

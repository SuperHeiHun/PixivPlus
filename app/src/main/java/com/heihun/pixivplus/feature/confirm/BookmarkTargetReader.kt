package com.heihun.pixivplus.feature.confirm

import com.heihun.pixivplus.core.util.ReflectUtil

/** JADX 将 h0() 显示为 getIsBookmarked()，后者不是 APK 中的真实方法名。 */
internal object BookmarkTargetReader {
    fun read(work: Any, kind: String, idField: String = "id", bookmarkedField: String = "isBookmarked"): InteractionTarget? {
        val id = ReflectUtil.readField(work, idField) as? Long ?: return null
        val bookmarked = ReflectUtil.readField(work, bookmarkedField) as? Boolean ?: return null
        if (id <= 0) return null
        return InteractionTarget(kind, id,
            if (bookmarked) InteractionAction.BOOKMARK_REMOVE else InteractionAction.BOOKMARK_ADD)
    }
}

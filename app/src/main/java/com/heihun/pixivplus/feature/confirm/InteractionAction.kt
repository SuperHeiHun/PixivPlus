package com.heihun.pixivplus.feature.confirm

import com.heihun.pixivplus.core.config.ConfigKeys

/** 点击时的操作方向，不根据界面文案或颜色推测。 */
enum class InteractionAction(val textKey: String, val removing: Boolean) {
    BOOKMARK_ADD("interaction.bookmark_add", false),
    BOOKMARK_REMOVE("interaction.bookmark_remove", true),
    WATCHLIST_ADD("interaction.watchlist_add", false),
    WATCHLIST_REMOVE("interaction.watchlist_remove", true),
    FOLLOW_ADD("interaction.follow_add", false),
    FOLLOW_REMOVE("interaction.follow_remove", true);

    val configKey get() = when (this) {
        BOOKMARK_ADD -> ConfigKeys.CONFIRM_BOOKMARK_ADD
        BOOKMARK_REMOVE -> ConfigKeys.CONFIRM_BOOKMARK_REMOVE
        WATCHLIST_ADD -> ConfigKeys.CONFIRM_WATCHLIST_ADD
        WATCHLIST_REMOVE -> ConfigKeys.CONFIRM_WATCHLIST_REMOVE
        FOLLOW_ADD -> ConfigKeys.CONFIRM_FOLLOW_ADD
        FOLLOW_REMOVE -> ConfigKeys.CONFIRM_FOLLOW_REMOVE
    }
}

data class InteractionTarget(val kind: String, val id: Long, val action: InteractionAction)

/** 纯策略：配置门禁、目标/方向一致性以及一次性确认。 */
object InteractionPolicy {
    fun needsConfirmation(master: Boolean, selected: Boolean) = master && selected
    fun canReplay(expected: InteractionTarget, current: InteractionTarget?, active: Boolean) =
        active && expected.id > 0 && expected == current

    class Once {
        private var consumed = false
        fun consume(): Boolean {
            if (consumed) return false
            consumed = true
            return true
        }
    }
}

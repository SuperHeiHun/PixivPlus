package com.heihun.pixivplus.feature.confirm

import com.heihun.pixivplus.core.util.ReflectUtil

/** Exact APK contracts verified against the local button and listener method bodies. */
internal data class InteractionHostContract(
    val illustClass: String, val novelClass: String, val userClass: String,
    val workBase: String, val workId: String, val bookmarked: String,
    val userId: String, val followed: String, val accessBlocked: String,
    val likeWrapper: String, val byteVariant: Boolean,
    val watchButton: String, val watchBinding: String, val watchParameters: List<String>,
    val menuOpener: String, val menuItems: Map<Int, String>, val menuModel: String
) {
    fun isVariant(value: Any?, expected: Int): Boolean =
        if (byteVariant) value is Byte && value.toInt() == expected else value is Int && value == expected

    fun menuItemMatches(variant: Any?, item: Any?): Boolean = item != null &&
        menuItems.any { (key, name) -> isVariant(variant, key) && item.javaClass.name == name }

    fun bookmarkTarget(work: Any): InteractionTarget? {
        val kind = when (work.javaClass.name) {
            illustClass -> "illust"
            novelClass -> "novel"
            else -> return null
        }
        return BookmarkTargetReader.read(work, kind, workId, bookmarked)
    }

    fun followTarget(user: Any): InteractionTarget? {
        if (user.javaClass.name != userClass || ReflectUtil.readField(user, accessBlocked) == true) return null
        val id = ReflectUtil.readField(user, userId) as? Long ?: return null
        val state = ReflectUtil.readField(user, followed) as? Boolean ?: return null
        if (id <= 0) return null
        return InteractionTarget("user", id, if (state) InteractionAction.FOLLOW_REMOVE else InteractionAction.FOLLOW_ADD)
    }

    fun menuTarget(item: Any): InteractionTarget? {
        if (item.javaClass.name !in menuItems.values) return null
        val model = ReflectUtil.readField(item, "b")?.takeIf { it.javaClass.name == menuModel } ?: return null
        val id = ReflectUtil.readField(model, "d") as? Long ?: return null
        if (id <= 0) return null
        return InteractionTarget(item.javaClass.name, id, InteractionAction.WATCHLIST_REMOVE)
    }

    companion object {
        private const val ENTITY = "jp.pxv.android.domain.commonentity."
        private val legacy = InteractionHostContract(ENTITY + "PixivIllust", ENTITY + "PixivNovel", ENTITY + "PixivUser",
            "t67", "id", "isBookmarked", "id", "isFollowed", "isAccessBlockingUser",
            "q0", false, "sf0", "v13", listOf("long", "boolean", "long", "long", "ph", "long", "tg"),
            "a34", mapOf(2 to "h26", 3 to "j26"), "p26")
        private val current = InteractionHostContract("bk7", "gm7", "oo7", "wo7", "a", "g", "a", "f", "g",
            "i0", true, "ch0", "c83", listOf("long", "boolean", "long", "long", "xg", "long", "gg"),
            "i84", mapOf(2 to "ti6", 3 to "vi6"), "bj6")

        fun forHost(name: String, code: Long): InteractionHostContract? = when {
            name == "6.192.1" && code == 67458L -> legacy
            name == "6.208.0" && code == 71335L -> current
            else -> null
        }
    }
}

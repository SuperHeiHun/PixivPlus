package com.heihun.pixivplus.core.navigation

import com.heihun.pixivplus.core.translate.CaptionLinks

/** 仅生成固定的 Pixiv 站内目标；不从输入中猜测类型或提取任意 URL。 */
internal object IdJumpPolicy {
    enum class Type(val key: String, val path: String) {
        AUTHOR("author", "users"),
        ILLUST("illust", "illusts"),
        NOVEL("novel", "novels")
    }

    fun typeFromKey(value: String?): Type = Type.entries.firstOrNull { it.key == value } ?: Type.AUTHOR

    fun normalizeType(value: String): String = typeFromKey(value).key

    fun link(type: Type, input: String): CaptionLinks.Link? {
        val raw = input.trim()
        if (raw.isEmpty() || raw.length > 19 || raw.any { it !in '0'..'9' }) return null
        val id = raw.toLongOrNull()?.takeIf { it > 0 } ?: return null
        val web = when (type) {
            Type.AUTHOR -> "https://www.pixiv.net/users/$id"
            Type.ILLUST -> "https://www.pixiv.net/artworks/$id"
            Type.NOVEL -> "https://www.pixiv.net/novel/show.php?id=$id"
        }
        return CaptionLinks.Link(0, raw.length, "pixiv://${type.path}/$id", web)
    }
}

package com.heihun.pixivplus.adapt

/** Semantic field names verified against the 6.208.0 DEX, never applied by shape alone. */
internal object HostEntityFields {
    private val work = mapOf(
        "id" to "a", "title" to "b", "imageUrls" to "c", "user" to "d",
        "tags" to "e", "caption" to "f", "isBookmarked" to "g",
        "totalView" to "h", "totalBookmarks" to "i", "totalComments" to "j",
        "pageCount" to "l"
    )
    private val fields = mapOf(
        "bk7" to work + mapOf("type" to "r", "width" to "s", "height" to "t",
            "metaSinglePage" to "u", "metaPages" to "v"),
        "gm7" to work,
        "oo7" to mapOf("id" to "a", "name" to "b", "account" to "c",
            "comment" to "d", "profileImageUrls" to "e"),
        "kg4" to mapOf("medium" to "a", "large" to "b", "squareMedium" to "c"),
        "tr5" to mapOf("medium" to "a", "large" to "b", "squareMedium" to "c", "original" to "d"),
        "fn7" to mapOf("medium" to "a"),
        "ul7" to mapOf("originalImageUrl" to "a"),
        "rl7" to mapOf("imageUrls" to "a"),
        "ao7" to mapOf("name" to "a", "translatedName" to "b")
    )

    fun field(versionName: String, versionCode: Long, className: String, semanticName: String): String? {
        if (versionName != "6.208.0" || versionCode != 71335L) return null
        return fields[className]?.get(semanticName)
    }
}

package com.heihun.pixivplus.adapt

/** Thumbnail, native refresh and toolbar declarations checked in the local APKs. */
internal data class HostUiContract(
    val illustClass: String,
    val restrictionField: String,
    val aiField: String,
    val rankingHolder: String,
    val coverBase: String,
    val detailFragment: String,
    val workField: String,
    val workIdField: String?,
    val toolbarField: String,
    val menuUpdate: String,
    val refreshOwner: String,
    val refresh: String,
    val toolbarResource: String = "tool_bar",
    val navigationGetter: String = "getNavButtonView",
    val navigationField: String = "d"
) {
    companion object {
        private val legacy = HostUiContract("jp.pxv.android.domain.commonentity.PixivIllust",
            "xRestrict", "illustAiType", "h54", "ke0", "a44", "L", null, "o", "B", "d87", "n")
        private val current = HostUiContract("bk7", "q", "x", "fb4", "tf0", "u94", "K", "a", "t", "g0", "dq7", "H")

        fun forHost(name: String, code: Long): HostUiContract? = when {
            name == "6.192.1" && code == 67458L -> legacy
            name == "6.208.0" && code == 71335L -> current
            else -> null
        }
    }
}

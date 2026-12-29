package com.heihun.pixivplus.feature.authorprofile

internal object AuthorProfileLayoutPolicy {
    fun isProfileHeader(adapterPosition: Int, itemViewType: Int, holderClassName: String,
        expectedHolder: String = "cja"): Boolean = adapterPosition == 0 && itemViewType == 0 &&
        holderClassName in setOf(expectedHolder, "defpackage.$expectedHolder")
}

package com.heihun.pixivplus.feature.authorprofile

/** A rendered biography must still belong to the same author and native text binding. */
internal object AuthorProfileBioLinkPolicy {
    const val PROFILE_ACTIVITY = "jp.pxv.android.feature.userprofile.activity.UserProfileActivity"

    fun matchesBinding(activityClass: String, authorId: Long, currentAuthorId: Long,
                       source: String, rendered: String): Boolean =
        activityClass == PROFILE_ACTIVITY && authorId > 0 && authorId == currentAuthorId &&
            source.isNotEmpty() && source.length <= 128 * 1024 && source == rendered

    fun canOpen(profileEnabled: Boolean, captionLinksEnabled: Boolean,
                bindingCurrent: Boolean): Boolean = profileEnabled && captionLinksEnabled && bindingCurrent

    fun matchingHtml(source: String, bio: String, html: String): String =
        html.takeIf { source == bio && it.length <= 128 * 1024 }.orEmpty()
}

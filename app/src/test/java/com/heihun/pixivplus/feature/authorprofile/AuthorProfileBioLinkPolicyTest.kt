package com.heihun.pixivplus.feature.authorprofile

import com.heihun.pixivplus.core.translate.CaptionLinks
import com.heihun.pixivplus.core.translate.LinkNavigationPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthorProfileBioLinkPolicyTest {
    @Test fun `native profile bio binding must match its activity uid and rendered text`() {
        val activity = AuthorProfileBioLinkPolicy.PROFILE_ACTIVITY
        assertTrue(AuthorProfileBioLinkPolicy.matchesBinding(activity, 42, 42, "bio", "bio"))
        assertFalse(AuthorProfileBioLinkPolicy.matchesBinding(activity, 42, 43, "bio", "bio"))
        assertFalse(AuthorProfileBioLinkPolicy.matchesBinding("other.Activity", 42, 42, "bio", "bio"))
        assertFalse(AuthorProfileBioLinkPolicy.matchesBinding(activity, 42, 42, "bio", "other"))
    }

    @Test fun `caption links setting gates biography clicks`() {
        assertTrue(AuthorProfileBioLinkPolicy.canOpen(profileEnabled = true, captionLinksEnabled = true, bindingCurrent = true))
        assertFalse(AuthorProfileBioLinkPolicy.canOpen(profileEnabled = true, captionLinksEnabled = false, bindingCurrent = true))
        assertFalse(AuthorProfileBioLinkPolicy.canOpen(profileEnabled = false, captionLinksEnabled = true, bindingCurrent = true))
        assertFalse(AuthorProfileBioLinkPolicy.canOpen(profileEnabled = true, captionLinksEnabled = true, bindingCurrent = false))
    }

    @Test fun `external confirmation is required for bio web links`() {
        val external = CaptionLinks.find("Visit https://example.test/profile").single()
        val pixiv = CaptionLinks.find("Visit https://www.pixiv.net/users/42").single()
        assertTrue(LinkNavigationPolicy.needsConfirmation(true, external))
        assertFalse(LinkNavigationPolicy.needsConfirmation(false, external))
        assertFalse(LinkNavigationPolicy.needsConfirmation(true, pixiv))
    }

    @Test fun `HTML source is used only for exact biography text`() {
        val html = "Bio <a href=\"https://example.test\">link</a>"
        assertEquals(html, AuthorProfileBioLinkPolicy.matchingHtml("Bio link", "Bio link", html))
        assertEquals("", AuthorProfileBioLinkPolicy.matchingHtml("stale text", "Bio link", html))
    }
}

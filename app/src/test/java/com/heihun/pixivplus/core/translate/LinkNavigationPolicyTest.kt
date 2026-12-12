package com.heihun.pixivplus.core.translate

import java.net.URLEncoder
import org.junit.Assert.*
import org.junit.Test

class LinkNavigationPolicyTest {
    private fun jump(url: String) = "https://www.pixiv.net/jump.php?" + URLEncoder.encode(url, "UTF-8")
    @Test fun `unwrap encoded raw and nested jump without decoding destination twice`() {
        val url = "https://example.com/a?token=a%2Bb+c&other=2#anchor"
        assertEquals(url, LinkNavigationPolicy.originalUrl(jump(url)))
        assertEquals(url, LinkNavigationPolicy.originalUrl(jump(jump(url))))
        assertEquals(url, LinkNavigationPolicy.originalUrl("https://www.pixiv.net/jump.php?$url"))
        assertEquals(url, LinkNavigationPolicy.originalUrl("https://www.pixiv.net/jump.php?url=" + URLEncoder.encode(url, "UTF-8")))
        assertEquals(url, CaptionLinks.fromUrl(jump(url), 0, 10)!!.webUrl)
    }
    @Test fun `only genuine pixiv jump is unwrapped`() {
        for (url in listOf("https://evilpixiv.net/jump.php?https://example.com", "https://pixiv.net.evil.com/jump.php?x", "https://www.pixiv.net:8080/jump.php?x", "https://example.com/?url=https://pixiv.net/users/42"))
            assertEquals(url, LinkNavigationPolicy.originalUrl(url))
    }
    @Test fun `unsafe malformed and overly nested destinations are rejected`() {
        for (url in listOf("javascript:alert(1)", "intent://x", "file:///x", "https://www.pixiv.net/jump.php", "https://www.pixiv.net/jump.php?%ZZ"))
            assertNull(url, LinkNavigationPolicy.originalUrl(url))
        assertNull(LinkNavigationPolicy.originalUrl(jump("javascript:alert(1)")))
        var nested = "https://example.com"
        repeat(6) { nested = jump(nested) }
        assertNull(LinkNavigationPolicy.originalUrl(nested))
    }
    @Test fun `pixiv references including wrapped ones bypass confirmation only on real host and path`() {
        for (url in listOf("user/42", "illust/7", "novel/9", "https://www.pixiv.net/en/users/42", jump("https://www.pixiv.net/artworks/7"))) {
            val link = CaptionLinks.fromUrl(url, 0, 5)!!
            assertFalse(LinkNavigationPolicy.needsConfirmation(true, link))
        }
        for (url in listOf("https://example.com/users/42", "https://evilpixiv.net/illust/7", "https://www.pixiv.net/jump.php?https://example.com", "https://fanbox.cc/@official")) {
            val link = CaptionLinks.fromUrl(url, 0, 5)!!
            assertTrue(LinkNavigationPolicy.needsConfirmation(true, link))
            assertFalse(LinkNavigationPolicy.needsConfirmation(false, link))
        }
    }
}

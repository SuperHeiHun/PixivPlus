package com.heihun.pixivplus.core.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AuthorProfilePayloadTest {
    @Test fun `same uid returns standalone links without biography links`() {
        val json = """{"body":{"userId":"42","comment":"Bio and contact","commentHtml":"Bio and <a href=\"https://example.test/contact\">contact</a>","webpage":"https://home.test/@author","booth_url":"https://booth.pm/author","background_image_url":"https://img.test/background.jpg","social":{"twitter":{"url":"https://twitter.com/author"},"fanbox":{"url":"https://fanbox.cc/@author"},"email":{"url":"author@example.test"}}}}"""
        val content = AuthorProfilePayload.parseWebProfile(json, 42)!!
        assertEquals(setOf("https://home.test/@author", "https://twitter.com/author",
            "https://fanbox.cc/@author", "mailto:author@example.test"),
            content.links.map { it.url }.toSet())
        assertEquals("Bio and contact", content.bio)
        assertEquals("Bio and <a href=\"https://example.test/contact\">contact</a>", content.bioHtml)
    }

    @Test fun `wrong uid or failed ajax response is ignored`() {
        val json = """{"body":{"userId":"43","comment":"wrong","webpage":"https://x.test"}}"""
        assertNull(AuthorProfilePayload.parseWebProfile(json, 42))
        assertNull(AuthorProfilePayload.parseWebProfile("{}", 42))
    }

    @Test fun `unsafe or malformed external links are rejected`() {
        val json = """{"body":{"userId":"42","comment":"","social":{"bad":{"url":"javascript:alert(1)"},"credential":{"url":"https://user:pass@bad.test"},"good":{"url":"https://safe.test/path"},"fake-mail":{"url":"mailto:not a valid address"}}}}"""
        val content = AuthorProfilePayload.parseWebProfile(json, 42)!!
        assertEquals(listOf("https://safe.test/path"), content.links.map { it.url })
    }
}

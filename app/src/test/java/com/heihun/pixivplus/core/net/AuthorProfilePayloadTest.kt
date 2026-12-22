package com.heihun.pixivplus.core.net

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AuthorProfilePayloadTest {
    @Test fun `only exact app user detail requests are matched`() {
        assertEquals(42L, AuthorProfilePayload.authorId("GET", "https://app-api.pixiv.net/v1/user/detail?user_id=42"))
        assertNull(AuthorProfilePayload.authorId("POST", "https://app-api.pixiv.net/v1/user/detail?user_id=42"))
        assertNull(AuthorProfilePayload.authorId("GET", "https://app-api.pixiv.net.evil.test/v1/user/detail?user_id=42"))
        assertNull(AuthorProfilePayload.authorId("GET", "https://app-api.pixiv.net/v1/user/detail?user_id=0"))
    }

    @Test fun `same author web profile restores comment and independent links`() {
        val app = """{"user":{"id":42,"comment":"hidden"},"profile":{"webpage":"","twitter_url":""}}"""
        val web = """{"body":{"user":{"id":42,"comment":"Bio https://example.test"},"profile":{"webpage":"https://fanbox.cc/@author","twitter_account":"author","twitter_url":"https://x.com/author","social":{"fanbox":{"url":"https://fanbox.cc/@author"}}}}}"""
        val merged = JSONObject(AuthorProfilePayload.merge(app, web, 42)!!)
        assertEquals("Bio https://example.test\nhttps://fanbox.cc/@author\nhttps://x.com/author",
            merged.getJSONObject("user").getString("comment"))
        val profile = merged.getJSONObject("profile")
        assertEquals("https://fanbox.cc/@author", profile.getString("webpage"))
        assertEquals("https://x.com/author", profile.getString("twitter_url"))
        assertEquals("https://fanbox.cc/@author", profile.getJSONObject("social").getJSONObject("fanbox").getString("url"))
    }

    @Test fun `wrong author or incomplete web payload is ignored`() {
        val app = """{"user":{"id":42,"comment":"original"},"profile":{}}"""
        val other = """{"body":{"user":{"id":43,"comment":"wrong"},"profile":{"webpage":"https://x.test"}}}"""
        assertNull(AuthorProfilePayload.merge(app, other, 42))
        assertNull(AuthorProfilePayload.merge(app, "{}", 42))
    }

    @Test fun `unsafe social schemes are not injected into the visible profile text`() {
        val app = """{"user":{"id":42,"comment":""},"profile":{}}"""
        val web = """{"body":{"user":{"id":42,"comment":""},"profile":{"social":{"bad":{"url":"javascript:alert(1)"},"ok":{"url":"https://safe.test/@author"}}}}}"""
        val comment = JSONObject(AuthorProfilePayload.merge(app, web, 42)!!).getJSONObject("user").getString("comment")
        assertEquals("https://safe.test/@author", comment)
    }
}

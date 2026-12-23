package com.heihun.pixivplus.feature.pawchive

import java.net.URLEncoder
import com.heihun.pixivplus.core.net.AuthorProfilePayload
import org.junit.Assert.*
import org.junit.Test

class PawchiveSearchPolicyTest {
    private val patreon = PawchiveSearchPolicy.Service.PATREON

    @Test fun `patreon legacy and modern creator links yield service scoped names`() {
        for (url in listOf("https://patreon.com/Artist_Name", "www.patreon.com/Artist_Name/posts",
            "https://www.patreon.com/c/Artist_Name/membership", "https://PATREON.com/c/Artist_Name?utm_source=pixiv",
            "https://www.patreon.com/cw/Artist_Name", "https://www.patreon.com/cw/Artist_Name/posts",
            "https://www.patreon.com/cw/Artist_Name/membership?l=en#tiers")) {
            assertEquals(url, "Artist_Name", PawchiveSearchPolicy.registrationName(url, patreon))
            assertNull(url, PawchiveSearchPolicy.registrationName(url))
        }
        assertNull(PawchiveSearchPolicy.registrationName("https://artist.fanbox.cc", patreon))
    }

    @Test fun `patreon rejects reserved numeric user posts and deceptive destinations`() {
        for (url in listOf("https://patreon.com/user?u=123", "https://patreon.com/posts/title-123",
            "https://patreon.com/login", "https://patreon.com/12345", "https://patreon.com/c/",
            "https://patreon.com/cw/", "https://patreon.com/cw", "https://patreon.com/cw/user?u=123",
            "https://patreon.com.evil.test/artist", "https://evil.patreon.com/artist",
            "https://patreon.com@evil.test/artist", "https://user@patreon.com/artist",
            "https://patreon.com:8080/artist", "javascript:patreon.com/artist")) {
            assertNull(url, PawchiveSearchPolicy.registrationName(url, patreon))
        }
    }

    @Test fun `patreon never offers pixiv display name as username query`() {
        assertNull(PawchiveSearchPolicy.usernameQuery("Pixiv Display Name", patreon))
        assertEquals("Pixiv Display Name", PawchiveSearchPolicy.usernameQuery("Pixiv Display Name", PawchiveSearchPolicy.Service.FANBOX))
        assertNull(PawchiveSearchPolicy.usernameQuery(" ", PawchiveSearchPolicy.Service.FANBOX))
        assertNull(PawchiveSearchPolicy.usernameQuery(null, patreon))
    }

    @Test fun `canonical patreon slugs preserve spelling and deduplicate case insensitive`() {
        val sources = listOf("https://www.patreon.com/cw/TheChainMan1/membership?l=en",
            "https://patreon.com/c/thechainman1", "https://patreon.com/TheChainMan1/posts")
        assertEquals(listOf("TheChainMan1"), PawchiveSearchPolicy.registrationNamesFromSources(sources, patreon))
        assertEquals("https://pawchive.pw/artists?service=patreon&q=TheChainMan1",
            PawchiveSearchPolicy.searchUrl(PawchiveSearchPolicy.registrationNamesFromSources(sources, patreon).single(), patreon))
    }

    @Test fun `patreon html and wrapped links deduplicate without mixing services`() {
        val jump = "https://www.pixiv.net/jump.php?" + URLEncoder.encode("https://patreon.com/c/other", "UTF-8")
        val sources = listOf("https://same.fanbox.cc/ https://patreon.com/same",
            "<a href=\"https://www.patreon.com/c/same\">support</a> $jump")
        assertEquals(listOf("same", "other"), PawchiveSearchPolicy.registrationNamesFromSources(sources, patreon))
        assertEquals(listOf("same"), PawchiveSearchPolicy.registrationNamesFromSources(sources))
    }

    @Test fun `search keeps selected service and encodes query`() {
        assertEquals("https://pawchive.pw/artists?service=patreon&q=" + URLEncoder.encode("作者 & + # /?", "UTF-8"),
            PawchiveSearchPolicy.searchUrl("作者 & + # /?", patreon))
        assertNull(PawchiveSearchPolicy.searchUrl(" ", patreon))
        assertNull(PawchiveSearchPolicy.searchUrl("a".repeat(201), patreon))
        assertTrue(PawchiveSearchPolicy.registrationNames("a".repeat(128 * 1024 + 1), patreon).isEmpty())
    }

    @Test fun `restored web biography and html supply links while native comment is empty`() {
        val json = """{"error":false,"body":{"userId":"11","comment":"https://restored.fanbox.cc/","commentHtml":"<a href='https://patreon.com/c/restored_artist'>support</a>"}}"""
        val profile = AuthorProfilePayload.parseWebProfile(json, 11)!!
        val sources = listOf("", profile.bio, profile.bioHtml)
        assertEquals(listOf("restored"), PawchiveSearchPolicy.registrationNamesFromSources(sources))
        assertEquals(listOf("restored_artist"), PawchiveSearchPolicy.registrationNamesFromSources(sources, patreon))
        assertNull(AuthorProfilePayload.parseWebProfile(json, 12))
    }
    @Test fun `fanbox registration without scheme is searchable but email is not`() {
        assertEquals("erosenro", PawchiveSearchPolicy.registrationName("erosenro.fanbox.cc/"))
        assertEquals(listOf("erosenro"), PawchiveSearchPolicy.registrationNames("FANBOX: erosenro.fanbox.cc/posts/13064678。"))
        assertTrue(PawchiveSearchPolicy.registrationNames("user@erosenro.fanbox.cc").isEmpty())
    }
    @Test fun `illust menu only searches visible current positive work in foreground`() {
        assertTrue(PawchiveSearchPolicy.isCurrentIllust(7, 7, true))
        assertFalse(PawchiveSearchPolicy.isCurrentIllust(7, 8, true))
        assertFalse(PawchiveSearchPolicy.isCurrentIllust(7, null, true))
        assertFalse(PawchiveSearchPolicy.isCurrentIllust(7, 7, false))
        assertFalse(PawchiveSearchPolicy.isCurrentIllust(0, 0, true))
    }
    @Test fun `fanbox subdomain and at name routes extract registration not numeric user ID`() {
        for (url in listOf("https://official.fanbox.cc/", "https://fanbox.cc/@official", "https://www.fanbox.cc/@official/posts/42", "https://OFFICIAL.fanbox.cc/posts/42?x=1"))
            assertEquals(url, "official", PawchiveSearchPolicy.registrationName(url))
    }
    @Test fun `screenshot fanbox third level registration is recognized with root and post urls`() {
        assertEquals("erosenro", PawchiveSearchPolicy.registrationName("https://erosenro.fanbox.cc/"))
        assertEquals(listOf("erosenro"), PawchiveSearchPolicy.registrationNames(
            "2K60: https://erosenro.fanbox.cc/posts/13064678\nFANBOX: https://erosenro.fanbox.cc/\nX: twitter/ErosEnro"))
    }
    @Test fun `restored displayed caption supplies registration when entity caption is empty`() {
        val restored = "FANBOX: https://erosenro.fanbox.cc/"
        val html = "<a href=\"https://erosenro.fanbox.cc/\">FANBOX</a>"
        assertEquals(listOf("erosenro"), PawchiveSearchPolicy.registrationNamesFromSources(listOf("", restored, html)))
        assertEquals(listOf("erosenro"), PawchiveSearchPolicy.registrationNamesFromSources(listOf("FANBOX", html)))
    }
    @Test fun `unrelated ambiguous and deceptive links do not produce registration`() {
        for (url in listOf("https://api.fanbox.cc/", "https://www.fanbox.cc/", "https://fanbox.cc/creators/find", "https://pixiv.net/fanbox/creator/42", "https://official.fanbox.cc.evil.com/", "https://official.fanbox.cc@evil.com", "https://a.b.fanbox.cc/", "https://fanbox.cc/@bad_name", "https://fanbox.cc:8080/@official"))
            assertNull(url, PawchiveSearchPolicy.registrationName(url))
    }
    @Test fun `comment html and wrapped fanbox links are deduplicated without network calls`() {
        val jump = "https://www.pixiv.net/jump.php?" + URLEncoder.encode("https://fanbox.cc/@second", "UTF-8")
        assertEquals(listOf("official", "second"), PawchiveSearchPolicy.registrationNames(
            "<a href=\"https://official.fanbox.cc/\">FANBOX</a> https://fanbox.cc/@official $jump"))
        assertTrue(PawchiveSearchPolicy.registrationNames("No FANBOX link").isEmpty())
    }
    @Test fun `search encodes chosen exact username or registration and uses verified fanbox filter`() {
        val name = "作者 & + # /?"
        assertEquals("https://pawchive.pw/artists?service=fanbox&q=" + URLEncoder.encode(name, "UTF-8"), PawchiveSearchPolicy.searchUrl(name))
        assertEquals("https://pawchive.pw/artists?service=fanbox&q=official", PawchiveSearchPolicy.searchUrl(" official "))
        assertNull(PawchiveSearchPolicy.searchUrl(" "))
    }
}

package com.heihun.pixivplus.feature.pawchive

import java.net.URLEncoder
import org.junit.Assert.*
import org.junit.Test

class PawchiveSearchPolicyTest {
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

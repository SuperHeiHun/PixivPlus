package com.heihun.pixivplus.core.navigation

import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.translate.CaptionLinks
import com.heihun.pixivplus.core.translate.LinkNavigationPolicy
import org.junit.Assert.*
import org.junit.Test

class IdJumpPolicyTest {
    @Test fun authorIdOpensAuthorProfile() {
        val link = IdJumpPolicy.link(IdJumpPolicy.Type.AUTHOR, "123")!!
        assertEquals("pixiv://users/123", link.deepLink)
        assertEquals("https://www.pixiv.net/users/123", link.webUrl)
    }

    @Test fun illustrationAndMangaUseWorkDestination() {
        val link = IdJumpPolicy.link(IdJumpPolicy.Type.ILLUST, "123")!!
        assertEquals("pixiv://illusts/123", link.deepLink)
        assertEquals("https://www.pixiv.net/artworks/123", link.webUrl)
    }

    @Test fun novelIdUsesNovelDestination() {
        val link = IdJumpPolicy.link(IdJumpPolicy.Type.NOVEL, "123")!!
        assertEquals("pixiv://novels/123", link.deepLink)
        assertEquals("https://www.pixiv.net/novel/show.php?id=123", link.webUrl)
    }

    @Test fun outerWhitespaceAndLeadingZerosAreNormalized() {
        assertEquals("pixiv://users/123", IdJumpPolicy.link(IdJumpPolicy.Type.AUTHOR, " \n000123\t")!!.deepLink)
    }

    @Test fun blankZeroAndSignedValuesAreRejected() {
        for (value in listOf("", " ", "0", "000", "-1", "+1"))
            for (type in IdJumpPolicy.Type.entries) assertNull(value, IdJumpPolicy.link(type, value))
    }

    @Test fun nonAsciiNumbersAndEmbeddedWhitespaceAreRejected() {
        for (value in listOf("１２３", "١٢٣", "1 23", "12\n3", "1.5", "1e3", "123abc", "123/456"))
            assertNull(value, IdJumpPolicy.link(IdJumpPolicy.Type.ILLUST, value))
    }

    @Test fun oversizedIdsAreRejectedWithoutTruncation() {
        assertNull(IdJumpPolicy.link(IdJumpPolicy.Type.AUTHOR, "9223372036854775808"))
        assertNull(IdJumpPolicy.link(IdJumpPolicy.Type.AUTHOR, "1".repeat(2000)))
        assertNull(IdJumpPolicy.link(IdJumpPolicy.Type.AUTHOR, "0".repeat(20) + "1"))
    }

    @Test fun maximumPositiveLongIsPreserved() {
        assertEquals("pixiv://novels/9223372036854775807",
            IdJumpPolicy.link(IdJumpPolicy.Type.NOVEL, Long.MAX_VALUE.toString())!!.deepLink)
    }

    @Test fun inputCannotSupplyExternalLinksOrOverrideType() {
        for (value in listOf("https://www.pixiv.net/users/123", "pixiv://illusts/123", "users/123",
                "https://evil.example/123", "123?user_id=456"))
            assertNull(value, IdJumpPolicy.link(IdJumpPolicy.Type.NOVEL, value))
    }

    @Test fun everyTargetRoundTripsThroughExistingInternalNavigationWithoutExternalConfirmation() {
        for (type in IdJumpPolicy.Type.entries) {
            val link = IdJumpPolicy.link(type, "123")!!
            assertEquals(link.deepLink, CaptionLinks.fromUrl(link.deepLink, 0, link.deepLink.length)!!.deepLink)
            assertEquals(link.deepLink, CaptionLinks.fromUrl(link.webUrl, 0, link.webUrl.length)!!.deepLink)
            assertFalse(LinkNavigationPolicy.needsConfirmation(true, link))
        }
    }

    @Test fun savedJumpTypeDefaultsToAuthorAndNormalizesStoredValues() {
        assertEquals("author", ConfigKeys.ID_JUMP_TYPE.defaultValue)
        assertEquals("author", ConfigKeys.ID_JUMP_TYPE.decode("author"))
        assertEquals("illust", ConfigKeys.ID_JUMP_TYPE.decode("illust"))
        assertEquals("novel", ConfigKeys.ID_JUMP_TYPE.decode("novel"))
        assertEquals("author", ConfigKeys.ID_JUMP_TYPE.decode("unknown"))
        assertEquals("author", ConfigKeys.ID_JUMP_TYPE.encode(""))
        assertEquals("novel", ConfigKeys.ID_JUMP_TYPE.encode("novel"))
        assertFalse(ConfigKeys.ID_JUMP_TYPE.name in ConfigKeys.LOCAL_ONLY_NAMES)
    }

    @Test fun savedJumpTypeRoundTripsThroughPolicy() {
        for (type in IdJumpPolicy.Type.entries) {
            assertEquals(type, IdJumpPolicy.typeFromKey(ConfigKeys.ID_JUMP_TYPE.decode(type.key)))
            assertEquals(type.key, IdJumpPolicy.normalizeType(type.key))
        }
        assertEquals(IdJumpPolicy.Type.AUTHOR, IdJumpPolicy.typeFromKey(null))
        assertEquals(IdJumpPolicy.Type.AUTHOR, IdJumpPolicy.typeFromKey("ILLUST"))
    }
}

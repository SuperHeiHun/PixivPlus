package com.heihun.pixivplus.adapt

import org.junit.Assert.*
import org.junit.Test

class HostEntityFieldsTest {
    private fun field(type: String, name: String) = HostEntityFields.field("6.208.0", 71335, type, name)

    @Test fun commonWorkFieldsMatchForIllustAndNovel() {
        for (type in listOf("bk7", "gm7")) {
            assertEquals("d", field(type, "user"))
            assertEquals("f", field(type, "caption"))
            assertEquals("g", field(type, "isBookmarked"))
            assertEquals("l", field(type, "pageCount"))
        }
    }

    @Test fun illustSpecificFieldsAreNotAppliedToNovel() {
        for ((name, expected) in mapOf("type" to "r", "width" to "s", "height" to "t",
            "metaSinglePage" to "u", "metaPages" to "v")) {
            assertEquals(expected, field("bk7", name))
            assertNull(field("gm7", name))
        }
    }

    @Test fun nestedImageAndUserContractsAreDistinct() {
        assertEquals("b", field("oo7", "name"))
        assertEquals("c", field("oo7", "account"))
        assertEquals("e", field("oo7", "profileImageUrls"))
        assertEquals("a", field("rl7", "imageUrls"))
        assertEquals("d", field("tr5", "original"))
        assertEquals("a", field("ul7", "originalImageUrl"))
        assertNull(field("kg4", "original"))
    }

    @Test fun unknownBuildsAndLookalikeClassesAreRejected() {
        assertNull(HostEntityFields.field("6.192.1", 67458, "bk7", "user"))
        assertNull(HostEntityFields.field("6.208.0", 67458, "bk7", "user"))
        assertNull(HostEntityFields.field("6.209.0", 71335, "bk7", "user"))
        assertNull(field("other.bk7", "user"))
        assertNull(field("bk7", "unknown"))
    }
}

package com.heihun.pixivplus.feature.caption

import org.junit.Assert.*
import org.junit.Test

class CaptionLinkTargetPolicyTest {
    private val entity = Any()
    private val text: CharSequence = StringBuilder("same label")
    @Test fun currentBindingCanRefreshAndOpen() {
        assertTrue(CaptionLinkTargetPolicy.matches(entity, 7, text, entity, 7, text))
    }
    @Test fun sameTextValueIsNotSameRender() {
        assertFalse(CaptionLinkTargetPolicy.matches(entity, 7, text, entity, 7, StringBuilder("same label")))
    }
    @Test fun sameIdWithNewEntityDoesNotReuseHref() {
        assertFalse(CaptionLinkTargetPolicy.matches(entity, 7, text, Any(), 7, text))
    }
    @Test fun changedIdCannotOpenOldLink() {
        assertFalse(CaptionLinkTargetPolicy.matches(entity, 7, text, entity, 8, text))
    }
    @Test fun missingInvalidAndCollectedTargetsReject() {
        assertFalse(CaptionLinkTargetPolicy.matches(null, 7, text, entity, 7, text))
        assertFalse(CaptionLinkTargetPolicy.matches(entity, 0, text, entity, 0, text))
        assertFalse(CaptionLinkTargetPolicy.matches(entity, 7, null, entity, 7, null))
        assertFalse(CaptionLinkTargetPolicy.matches(entity, 7, text, null, null, text))
    }
}

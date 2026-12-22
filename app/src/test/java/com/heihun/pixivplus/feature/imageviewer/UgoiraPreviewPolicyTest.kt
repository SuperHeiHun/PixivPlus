package com.heihun.pixivplus.feature.imageviewer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UgoiraPreviewPolicyTest {
    @Test fun acceptsOnlyTheSelectedAnimation() {
        assertTrue(UgoiraPreviewPolicy.matches(42, 0, listOf(UgoiraPreviewPolicy.url(42))))
        assertFalse(UgoiraPreviewPolicy.matches(43, 0, listOf(UgoiraPreviewPolicy.url(42))))
    }

    @Test fun neverInterceptsStaticImagesOrOtherPages() {
        assertFalse(UgoiraPreviewPolicy.matches(42, 0, listOf("https://example.com/cover.jpg")))
        assertFalse(UgoiraPreviewPolicy.matches(42, 1, listOf(UgoiraPreviewPolicy.url(42))))
        assertFalse(UgoiraPreviewPolicy.matches(42, 0, listOf(UgoiraPreviewPolicy.url(42), "other")))
    }

    @Test fun rejectsMissingOrInvalidSessionIdentity() {
        assertFalse(UgoiraPreviewPolicy.matches(0, 0, listOf(UgoiraPreviewPolicy.url(0))))
        assertFalse(UgoiraPreviewPolicy.matches(42, 0, null))
        assertFalse(UgoiraPreviewPolicy.matches(42, 0, emptyList<Any>()))
    }
}

package com.heihun.pixivplus.feature.imageviewer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UgoiraPreviewPolicyTest {
    @Test fun waitsForPreloadedPageToSlideIntoView() {
        assertFalse(UgoiraPreviewPolicy.foreground(1000, 0))
        assertFalse(UgoiraPreviewPolicy.foreground(1000, 500))
        assertFalse(UgoiraPreviewPolicy.foreground(1000, 899))
        assertTrue(UgoiraPreviewPolicy.foreground(1000, 900))
        assertTrue(UgoiraPreviewPolicy.foreground(1000, 1000))
        assertFalse(UgoiraPreviewPolicy.foreground(0, 0))
    }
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

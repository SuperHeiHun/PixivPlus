package com.heihun.pixivplus.feature.imageviewer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UgoiraPreviewPolicyTest {
    @Test fun normalizesPlaybackPositionAcrossLoopBoundaries() {
        assertEquals(0, UgoiraPreviewPolicy.frame(10, 10))
        assertEquals(9, UgoiraPreviewPolicy.frame(-1, 10))
        assertEquals(3, UgoiraPreviewPolicy.frame(23, 10))
        assertEquals(0, UgoiraPreviewPolicy.frame(Int.MAX_VALUE, 1))
    }

    @Test fun emptyOrInvalidFrameSequencesHaveNoPosition() {
        assertEquals(0, UgoiraPreviewPolicy.frame(5, 0))
        assertEquals(0, UgoiraPreviewPolicy.frame(5, -1))
    }

    @Test fun preloadsOnlyImmediateNeighboursAndCurrentPage() {
        for (candidate in 0 until 7) {
            assertEquals(candidate in 2..4, UgoiraPreviewPolicy.loadTarget(3, candidate, 7))
        }
        assertFalse(UgoiraPreviewPolicy.adjacent(3, 3, 7))
        assertTrue(UgoiraPreviewPolicy.adjacent(3, 2, 7))
        assertTrue(UgoiraPreviewPolicy.adjacent(3, 4, 7))
    }

    @Test fun preloadDoesNotWrapAtFirstOrLastArtwork() {
        assertTrue(UgoiraPreviewPolicy.loadTarget(0, 1, 5))
        assertFalse(UgoiraPreviewPolicy.loadTarget(0, 4, 5))
        assertTrue(UgoiraPreviewPolicy.loadTarget(4, 3, 5))
        assertFalse(UgoiraPreviewPolicy.loadTarget(4, 0, 5))
        assertTrue(UgoiraPreviewPolicy.loadTarget(0, 0, 1))
    }

    @Test fun rejectsInvalidPagerPositionsWithoutOverflow() {
        assertFalse(UgoiraPreviewPolicy.loadTarget(0, 0, 0))
        assertFalse(UgoiraPreviewPolicy.loadTarget(-1, 0, 5))
        assertFalse(UgoiraPreviewPolicy.loadTarget(0, -1, 5))
        assertFalse(UgoiraPreviewPolicy.loadTarget(5, 4, 5))
        assertFalse(UgoiraPreviewPolicy.adjacent(Int.MIN_VALUE, Int.MAX_VALUE, Int.MAX_VALUE))
    }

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

package com.heihun.pixivplus.feature.caption

import com.heihun.pixivplus.core.config.ConfigKeys
import org.junit.Assert.*
import org.junit.Test

class CaptionCollapsePolicyTest {
    @Test fun `custom preview threshold follows actual line count`() {
        for (preview in listOf(1, 3, 12, 100)) {
            assertFalse(CaptionCollapsePolicy.canCollapse(true, true, preview, preview))
            assertTrue(CaptionCollapsePolicy.canCollapse(true, true, preview + 1, preview))
            assertFalse(CaptionCollapsePolicy.canCollapse(false, true, preview + 1, preview))
            assertFalse(CaptionCollapsePolicy.canCollapse(true, false, preview + 1, preview))
        }
    }
    @Test fun `invalid preview thresholds preserve default behavior`() {
        for (preview in listOf(-1, 0, 101, Int.MAX_VALUE)) {
            assertFalse(CaptionCollapsePolicy.canCollapse(true, true, 5, preview))
            assertTrue(CaptionCollapsePolicy.canCollapse(true, true, 6, preview))
        }
    }
    @Test fun `configuration only refresh keeps expanded state for the same work`() {
        val state = CaptionCollapsePolicy.State()
        state.bind(123, "caption")
        state.toggle()
        assertTrue(CaptionCollapsePolicy.canCollapse(true, true, 20, 3))
        state.bind(123, "caption")
        assertTrue(state.expanded)
        assertTrue(CaptionCollapsePolicy.canCollapse(true, true, 20, 12))
        state.bind(123, "caption")
        assertTrue(state.expanded)
    }
    @Test fun `position defaults to bottom and invalid persisted values fall back`() {
        assertEquals("bottom", ConfigKeys.CAPTION_COLLAPSE_POSITION.defaultValue)
        assertEquals("top", ConfigKeys.CAPTION_COLLAPSE_POSITION.decode("top"))
        assertEquals("bottom", ConfigKeys.CAPTION_COLLAPSE_POSITION.decode("unknown"))
        assertEquals("bottom", ConfigKeys.CAPTION_COLLAPSE_POSITION.encode("unknown"))
    }
    @Test fun `action moves above or below caption without disturbing adjacent children`() {
        assertEquals(2, CaptionCollapsePolicy.actionIndex(2, -1, "top"))
        assertEquals(3, CaptionCollapsePolicy.actionIndex(2, -1, "bottom"))
        assertEquals(2, CaptionCollapsePolicy.actionIndex(2, 3, "top"))
        assertEquals(3, CaptionCollapsePolicy.actionIndex(3, 2, "bottom"))
        assertEquals(2, CaptionCollapsePolicy.actionIndex(3, 2, "top"))
        assertEquals(3, CaptionCollapsePolicy.actionIndex(2, 3, "bottom"))
        assertEquals(1, CaptionCollapsePolicy.actionIndex(0, -1, "unknown"))
    }
    @Test fun `collapse is off by default`() {
        assertFalse(ConfigKeys.CAPTION_COLLAPSE_ENABLED.defaultValue)
        assertFalse(CaptionCollapsePolicy.canCollapse(false, true, 100))
    }
    @Test fun `only artwork captions strictly longer than five lines collapse`() {
        for (lines in 0..5) assertFalse(CaptionCollapsePolicy.canCollapse(true, true, lines))
        assertTrue(CaptionCollapsePolicy.canCollapse(true, true, 6))
        assertFalse(CaptionCollapsePolicy.canCollapse(true, false, 100))
    }
    @Test fun `same caption keeps expansion during link refresh or layout changes`() {
        val state = CaptionCollapsePolicy.State()
        state.bind(123, "caption")
        assertFalse(state.expanded)
        state.toggle()
        state.bind(123, "caption")
        assertTrue(state.expanded)
        state.toggle()
        assertFalse(state.expanded)
    }
    @Test fun `reused views and asynchronous caption replacement start collapsed`() {
        val state = CaptionCollapsePolicy.State()
        state.bind(123, "caption")
        state.toggle()
        state.bind(456, "caption")
        assertFalse(state.expanded)
        state.toggle()
        state.bind(456, "restored caption")
        assertFalse(state.expanded)
    }
    @Test fun `disabling or shortening captions resets expansion`() {
        val state = CaptionCollapsePolicy.State()
        state.bind(123, "caption")
        state.toggle()
        state.collapse()
        assertFalse(state.expanded)
    }
}

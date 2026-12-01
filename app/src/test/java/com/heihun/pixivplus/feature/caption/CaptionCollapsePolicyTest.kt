package com.heihun.pixivplus.feature.caption

import com.heihun.pixivplus.core.config.ConfigKeys
import org.junit.Assert.*
import org.junit.Test

class CaptionCollapsePolicyTest {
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

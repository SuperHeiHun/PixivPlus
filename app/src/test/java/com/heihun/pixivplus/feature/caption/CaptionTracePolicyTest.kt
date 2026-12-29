package com.heihun.pixivplus.feature.caption

import org.junit.Assert.*
import org.junit.Test

class CaptionTracePolicyTest {
    @Test fun startsEnabledForFirstOutcome() { assertTrue(CaptionTracePolicy.canRecord(0)) }
    @Test fun stopsExactlyAtProcessBudget() {
        assertTrue(CaptionTracePolicy.canRecord(CaptionTracePolicy.LIMIT - 1))
        assertFalse(CaptionTracePolicy.canRecord(CaptionTracePolicy.LIMIT))
        assertFalse(CaptionTracePolicy.canRecord(Int.MAX_VALUE))
    }
    @Test fun invalidCounterCannotRecord() { assertFalse(CaptionTracePolicy.canRecord(-1)) }
    @Test fun immediateAndPostedSnapshotsShareOneBudget() {
        var count = 0
        repeat(300) {
            repeat(2) { if (CaptionTracePolicy.canRecord(count)) count++ }
        }
        assertEquals(180, count)
        assertEquals(6, CaptionTracePolicy.PARENT_LIMIT)
    }
}

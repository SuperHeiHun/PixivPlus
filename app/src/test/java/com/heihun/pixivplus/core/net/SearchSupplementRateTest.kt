package com.heihun.pixivplus.core.net

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchSupplementRateTest {
    @Test fun `converts seconds and minutes per request to a bounded interval`() {
        assertEquals(1_000L, SearchSupplementRate.intervalMillis("1", SearchSupplementRate.SECONDS))
        assertEquals(5_000L, SearchSupplementRate.intervalMillis("5", SearchSupplementRate.SECONDS))
        assertEquals(120_000L, SearchSupplementRate.intervalMillis("2", SearchSupplementRate.MINUTES))
        assertEquals(500L, SearchSupplementRate.intervalMillis("2", SearchSupplementRate.PER_SECOND))
        assertEquals(100L, SearchSupplementRate.intervalMillis("10", SearchSupplementRate.PER_SECOND))
        assertEquals(1_000L, SearchSupplementRate.intervalMillis("0", SearchSupplementRate.SECONDS))
        assertEquals(3_600_000L, SearchSupplementRate.intervalMillis("999", SearchSupplementRate.MINUTES))
    }

    @Test fun `unknown units fall back to seconds`() {
        assertEquals(SearchSupplementRate.SECONDS, SearchSupplementRate.normalizeUnit("hours"))
        assertEquals(3_000L, SearchSupplementRate.intervalMillis("3", "hours"))
        assertEquals("10", SearchSupplementRate.normalizeAmount("100", SearchSupplementRate.PER_SECOND))
    }

    @Test fun `long waits skip page fetch instead of blocking search results`() {
        assertEquals(true, SearchSupplementRate.mayWaitForPermit(1_000L))
        assertEquals(false, SearchSupplementRate.mayWaitForPermit(1_501L))
        assertEquals(false, SearchSupplementRate.mayWaitForPermit(60_000L))
    }
}

package com.heihun.pixivplus.core.config

import org.junit.Assert.assertEquals
import org.junit.Test

class FilterThresholdTest {
    @Test fun `normalizes integer thresholds and disables invalid values`() {
        assertEquals("0", FilterThreshold.normalize(""))
        assertEquals("42", FilterThreshold.normalize(" 0042 "))
        assertEquals("0", FilterThreshold.normalize("-1"))
        assertEquals("0", FilterThreshold.normalize("1.5"))
        assertEquals("0", FilterThreshold.normalize("9223372036854775808"))
    }
}

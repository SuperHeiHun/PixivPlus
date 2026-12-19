package com.heihun.pixivplus.feature.copyid

import com.heihun.pixivplus.core.config.ConfigKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CopyIdPolicyTest {

    @Test
    fun `copy id setting is off by default and included in regular backup`() {
        assertFalse(ConfigKeys.COPY_ID_ENABLED.defaultValue)
        assertEquals("false", ConfigKeys.COPY_ID_ENABLED.encode(false))
        assertEquals("true", ConfigKeys.COPY_ID_ENABLED.encode(true))
        assertFalse(ConfigKeys.COPY_ID_ENABLED.decode("false"))
        assertTrue(ConfigKeys.COPY_ID_ENABLED.decode("true"))
        assertFalse(ConfigKeys.COPY_ID_ENABLED.name in ConfigKeys.LOCAL_ONLY_NAMES)
    }

    @Test
    fun `clipboard text contains only positive numeric ids`() {
        assertEquals("123456", CopyIdPolicy.format(123456L))
        assertEquals("1", CopyIdPolicy.format(1L))
        assertNull(CopyIdPolicy.format(0L))
        assertNull(CopyIdPolicy.format(-1L))
        assertNull(CopyIdPolicy.format(null))
    }

    @Test
    fun `target id wins and loaded entity is fallback only when target is invalid`() {
        assertEquals(100L, CopyIdPolicy.resolveId(100L, 200L))
        assertEquals(100L, CopyIdPolicy.resolveId(100L, null))
        assertEquals(200L, CopyIdPolicy.resolveId(0L, 200L))
        assertEquals(200L, CopyIdPolicy.resolveId(-1L, 200L))
        assertEquals(200L, CopyIdPolicy.resolveId(null, 200L))
        assertNull(CopyIdPolicy.resolveId(0L, 0L))
        assertNull(CopyIdPolicy.resolveId(-1L, null))
    }
}

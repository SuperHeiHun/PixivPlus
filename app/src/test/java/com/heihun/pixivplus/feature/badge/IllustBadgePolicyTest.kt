package com.heihun.pixivplus.feature.badge

import com.heihun.pixivplus.core.config.ConfigKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IllustBadgePolicyTest {

    @Test
    fun `badge setting is off by default`() {
        assertFalse(ConfigKeys.ILLUST_BADGE_ENABLED.defaultValue)
        assertEquals("false", ConfigKeys.ILLUST_BADGE_ENABLED.encode(false))
        assertTrue(ConfigKeys.ILLUST_BADGE_ENABLED.decode("true"))
        assertFalse(ConfigKeys.ILLUST_BADGE_ENABLED.decode("false"))
    }

    @Test
    fun `x restrict maps only R-18 and R-18G`() {
        assertEquals("R-18", IllustBadgePolicy.restrictedLabel(1))
        assertEquals("R-18G", IllustBadgePolicy.restrictedLabel(2))
        assertNull(IllustBadgePolicy.restrictedLabel(0))
        assertNull(IllustBadgePolicy.restrictedLabel(-1))
        assertNull(IllustBadgePolicy.restrictedLabel(3))
    }

    @Test
    fun `only illust ai type two marks AI-generated works`() {
        assertTrue(IllustBadgePolicy.isAiGenerated(2))
        assertFalse(IllustBadgePolicy.isAiGenerated(0))
        assertFalse(IllustBadgePolicy.isAiGenerated(1))
        assertFalse(IllustBadgePolicy.isAiGenerated(-1))
        assertFalse(IllustBadgePolicy.isAiGenerated(3))
    }

    @Test
    fun `all-age human works have no badge`() {
        assertFalse(IllustBadgePolicy.shouldShow(true, false, 0, 1))
        assertFalse(IllustBadgePolicy.shouldShow(true, false, 0, 0))
    }

    @Test
    fun `restricted and AI flags can show together`() {
        assertTrue(IllustBadgePolicy.shouldShow(true, false, 1, 1))
        assertTrue(IllustBadgePolicy.shouldShow(true, false, 2, 1))
        assertTrue(IllustBadgePolicy.shouldShow(true, false, 0, 2))
        assertTrue(IllustBadgePolicy.shouldShow(true, false, 2, 2))
    }

    @Test
    fun `disabled setting and visible covers hide badges`() {
        assertFalse(IllustBadgePolicy.shouldShow(false, false, 2, 2))
        assertFalse(IllustBadgePolicy.shouldShow(true, true, 2, 2))
        assertFalse(IllustBadgePolicy.shouldShow(false, true, 1, 2))
    }
}

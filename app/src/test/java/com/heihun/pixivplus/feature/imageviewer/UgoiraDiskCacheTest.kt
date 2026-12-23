package com.heihun.pixivplus.feature.imageviewer

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UgoiraDiskCacheTest {
    @get:Rule val temp = TemporaryFolder()
    @Test fun `duration normalizes and expires at boundary`() {
        assertEquals("30", UgoiraDiskCache.minutes("bad"))
        assertEquals("1", UgoiraDiskCache.minutes("0"))
        assertEquals("10080", UgoiraDiskCache.minutes("999999"))
        assertTrue(UgoiraDiskCache.fresh(1000, 1000 + 1799999, "30"))
        assertFalse(UgoiraDiskCache.fresh(1000, 1000 + 1800000, "30"))
        assertFalse(UgoiraDiskCache.fresh(1000, 999, "30"))
    }
    @Test fun `complete frames restore with exact identity and order`() {
        val root = temp.newFolder()
        val source = temp.newFile().apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val cache = UgoiraDiskCache(root)
        cache.save(42, "https://example.test/a.zip", 2, "30") { source }
        val frames = mutableListOf<Int>()
        assertTrue(cache.restore(42, "https://example.test/a.zip", 2, "30") { i, bytes ->
            frames.add(i); assertArrayEquals(source.readBytes(), bytes)
        })
        assertEquals(listOf(0, 1), frames)
        assertFalse(cache.restore(42, "other", 2, "30") { _, _ -> fail() })
        assertFalse(cache.restore(42, "https://example.test/a.zip", 1, "30") { _, _ -> fail() })
        File(root, "42/1.frame").delete()
        assertFalse(cache.restore(42, "https://example.test/a.zip", 2, "30") { _, _ -> fail() })
    }
    @Test fun `expired entries are removed on access`() {
        val root = temp.newFolder()
        val source = temp.newFile().apply { writeText("frame") }
        val cache = UgoiraDiskCache(root)
        cache.save(42, "url", 1, "30") { source }
        File(root, "42/complete").setLastModified(System.currentTimeMillis() - 1800001)
        assertFalse(cache.restore(42, "url", 1, "30") { _, _ -> fail() })
        assertFalse(File(root, "42").exists())
    }
}

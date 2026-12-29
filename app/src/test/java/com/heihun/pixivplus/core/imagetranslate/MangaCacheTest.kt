package com.heihun.pixivplus.core.imagetranslate

import com.heihun.pixivplus.feature.translate.MangaSession
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MangaCacheTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun refreshSkipsDerivedCacheWithoutReadingOrDeletingOriginal() {
        val root = temp.newFolder()
        val original = root.resolve("ocr").apply { writeText("original") }
        var reads = 0
        assertNull(MangaCache.reuse(true) { reads++; "old translation" })
        assertEquals(0, reads)
        assertEquals("original", original.readText())
        assertEquals("old translation", MangaCache.reuse(false) { reads++; "old translation" })
        assertEquals(1, reads)
        assertNull(MangaCache.reuse<String>(false) { null })
    }

    @Test fun expiryAndBudgetKeepNewestCompleteFiles() {
        val root = temp.newFolder()
        val now = System.currentTimeMillis()
        val cache = MangaCache(root)
        fun put(name: String, age: Long) = root.resolve(name).apply {
            writeBytes(ByteArray(10)); assertTrue(setLastModified(now - age))
        }
        put("old", MangaCache.TTL + 1000)
        put("new.part", 0)
        put("previous", 5000)
        put("current", 1000)
        cache.trim(now, 10)
        assertEquals(listOf("current"), root.list()!!.toList())
        assertTrue(cache.clear())
        assertFalse(root.exists())
    }

    @Test fun keysSeparateContextAndLayout() {
        val keys = listOf(listOf("ab", "c"), listOf("a", "bc"), listOf("ab", "c", "vertical"), listOf("ab", "c", "horizontal"))
        assertEquals(4, keys.map { MangaCache.key(*it.toTypedArray()) }.distinct().size)
    }

    @Test fun truncatedCacheTreatedAsMiss() {
        val root = temp.newFolder()
        root.resolve("key").writeText("bad")
        assertNull(MangaCache(root).page("key"))
        assertFalse(root.resolve("key").exists())
    }

    @Test fun batchRespectsVisiblePageWithoutRepeatingIt() {
        val pending = (0..4).toMutableSet()
        val actual = listOf(3, 3, 4, 0, 1).map { visible ->
            MangaSession.next(pending, visible).also { pending.remove(it) }
        }
        assertEquals(listOf(3, 0, 4, 1, 2), actual)
    }
}

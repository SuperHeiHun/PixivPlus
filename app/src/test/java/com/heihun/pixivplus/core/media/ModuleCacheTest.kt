package com.heihun.pixivplus.core.media

import org.junit.Assert.*
import org.junit.Test

class ModuleCacheTest {
    @get:org.junit.Rule val folder = org.junit.rules.TemporaryFolder()

    @Test fun translatedPagesAndOcrCountOnceAndClearTogether() {
        val root = folder.root.canonicalFile
        val manga = folder.newFolder("pixivplus-manga")
        manga.resolve("page").writeBytes(ByteArray(2048))
        manga.resolve("ocr").writeBytes(ByteArray(128))
        val retained = listOf("pixivplus-ocr", "pixivplus-manga-other", "coil", "exports").map {
            folder.newFolder(it).resolve("saved.png").apply { writeText("keep") }
        }
        assertEquals(2176L, ModuleCache.diskSize(root))
        assertEquals(2176L, ModuleCache.clearDisk(root))
        assertFalse(manga.exists())
        assertEquals(0L, ModuleCache.diskSize(root))
        assertTrue(retained.all { it.readText() == "keep" })
    }

    @Test fun `cache cleanup targets only module owned data directories`() {
        assertTrue(ModuleCache.ownsDirectoryName("pixivplus_downloads"))
        assertTrue(ModuleCache.ownsDirectoryName("plp_bodies"))
        assertTrue(ModuleCache.ownsDirectoryName("plp-media-${java.util.UUID.randomUUID()}"))
        assertFalse(ModuleCache.ownsDirectoryName("plp_libs"))
        assertFalse(ModuleCache.ownsDirectoryName("coil"))
        assertFalse(ModuleCache.ownsDirectoryName("plp-media-user-folder"))
        assertFalse(ModuleCache.ownsDirectoryName("shared_prefs"))
    }
}

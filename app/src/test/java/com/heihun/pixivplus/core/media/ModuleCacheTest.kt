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

    @Test fun modelsRuntimesAndPartialDownloadsAreNotCacheAndSurviveCleanup() {
        val root = folder.root.canonicalFile
        val models = folder.newFolder("pixivplus-ocr")
        val files = listOf("best/model.onnx", "fast/model.onnx", "nar/weights.onnx",
            "detector-d/model.onnx", "runtime/libonnxruntime.so", "download.part").mapIndexed { index, name ->
            models.resolve(name).apply { parentFile.mkdirs(); writeBytes(ByteArray(17 + index) { index.toByte() }) }
        }
        val before = files.map { it.readBytes().toList() }
        folder.newFolder("pixivplus-manga").resolve("page").writeBytes(ByteArray(100))
        assertFalse(ModuleCache.ownsDirectoryName(models.name))
        assertEquals(100L, ModuleCache.diskSize(root))
        assertEquals(100L, ModuleCache.clearDisk(root))
        assertEquals(before, files.map { it.readBytes().toList() })
        assertEquals(0L, ModuleCache.diskSize(root))
    }

    @Test fun modelOnlyStorageIsNeverReportedAsReclaimableCache() {
        val models = folder.newFolder("pixivplus-ocr")
        models.resolve("model.onnx").writeBytes(ByteArray(64))
        assertEquals(0L, ModuleCache.diskSize(folder.root.canonicalFile))
        assertEquals(0L, ModuleCache.clearDisk(folder.root.canonicalFile))
        assertEquals(64L, models.resolve("model.onnx").length())
    }
}

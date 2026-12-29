package com.heihun.pixivplus.core.imagetranslate

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile

class ModelStorageTest {
    @get:Rule val folder = TemporaryFolder()
    private fun length(file: File, size: Long) { file.parentFile!!.mkdirs(); RandomAccessFile(file, "rw").use { it.setLength(size) } }

    @Test fun installedAndInterruptedPacksCountTowardLimit() {
        val root = folder.root
        val part = File(root, "mtd-v0/model.onnx.part")
        length(File(root, "best/tessdata/jpn.traineddata"), ModelStorage.LIMIT - 10)
        length(part, 5)
        assertTrue(ModelStorage.fits(root, part, 10))
        assertFalse(ModelStorage.fits(root, part, 11))
        assertEquals(ModelStorage.LIMIT - 5, ModelStorage.used(root))
        assertThrows(IllegalStateException::class.java) { ModelStorage.requireSpace(root, part, 11) }
    }

    @Test fun failedReplacementDoesNotRemoveAnyInstalledPack() {
        val root = folder.root
        val model = JapaneseModels.Model("x", 3, "bad", "mtd-v0/model.onnx")
        val installed = model.file(root)
        installed.parentFile!!.mkdirs(); installed.writeText("old")
        length(File(root, "other/model.onnx"), ModelStorage.LIMIT - 3)
        assertThrows(IllegalStateException::class.java) { JapaneseModels.install(root, model, "abc".byteInputStream()) {} }
        assertEquals("old", installed.readText())
        assertFalse(File(installed.path + ".part").exists())
    }
}

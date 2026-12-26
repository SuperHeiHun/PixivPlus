package com.heihun.pixivplus.core.imagetranslate

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import com.heihun.pixivplus.core.config.ConfigKey
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.config.ConfigStore

class JapaneseModelsTest {
    @get:Rule val folder = TemporaryFolder()
    @Test fun standaloneNarAndExplicitSelectionsSurviveModelChanges() {
        val store = object : ConfigStore {
            val data = mutableMapOf<String, String>()
            override fun <T> get(key: ConfigKey<T>) = data[key.name]?.let(key.decode) ?: key.defaultValue
            override fun <T> put(key: ConfigKey<T>, value: T) { data[key.name] = key.encode(value) }
            override fun addListener(key: ConfigKey<*>, listener: (Any?) -> Unit) = Unit
            override fun removeListener(listener: (Any?) -> Unit) = Unit
        }
        val root = folder.root
        assertEquals(OcrMode.BEST, OcrMode.selected(root, store))
        for (model in listOf(NarModels.graph, NarModels.vocab)) {
            val file = model.file(root)
            file.parentFile!!.mkdirs()
            java.io.RandomAccessFile(file, "rw").use { it.setLength(model.size) }
        }
        assertEquals(OcrMode.NAR, OcrMode.selected(root, store))
        assertTrue(OcrMode.NAR.ready(root))
        assertFalse(OcrMode.BEST_NAR.ready(root))
        for (mode in OcrMode.entries) {
            store.put(ConfigKeys.MANGA_OCR_MODE, mode.name)
            assertEquals(mode, OcrMode.selected(root, store))
        }
        NarModels.remove(root)
        assertEquals(OcrMode.FAST_NAR, OcrMode.selected(root, store))
        assertFalse(OcrMode.NAR.ready(root))
    }
    @Test fun highAccuracyPairFitsStorageBudgetEvenDuringReplacement() {
        assertEquals(28_660_918L, JapaneseModels.downloadBytes)
        assertTrue(JapaneseModels.peakBytes <= 200L * 1024 * 1024)
    }

    @Test fun incompleteUpgradeKeepsFastPairAndNeverMixesFiles() {
        val root = folder.root
        val best = JapaneseModels.directory(root, JapaneseModels.BEST)
        fun fake(dir: java.io.File, name: String, size: Long) {
            val file = java.io.File(dir, "tessdata/$name.traineddata")
            file.parentFile!!.mkdirs()
            java.io.RandomAccessFile(file, "rw").use { it.setLength(size) }
        }
        fake(root, "jpn_vert", 3037480)
        fake(best, "jpn", 14330109)
        assertNull(JapaneseModels.version(root))
        fake(root, "jpn", 2471260)
        assertEquals(JapaneseModels.FAST, JapaneseModels.version(root))
        fake(best, "jpn_vert", 14330809)
        assertEquals(JapaneseModels.BEST, JapaneseModels.version(root))
        assertFalse(JapaneseModels.verify(root))
        assertTrue(OcrMode.FAST.ready(root))
        assertTrue(OcrMode.BEST.ready(root))
        JapaneseModels.remove(root, JapaneseModels.BEST)
        assertFalse(JapaneseModels.hasFiles(root, JapaneseModels.BEST))
        assertTrue(OcrMode.FAST.ready(root))
        JapaneseModels.remove(root, JapaneseModels.FAST)
        assertNull(JapaneseModels.version(root))
    }

    @Test fun modesUseDistinctCachesAndRequireTheirModels() {
        assertEquals(5, OcrMode.entries.map { it.cacheId }.distinct().size)
        assertTrue(OcrMode.entries.none { it.ready(folder.root) })
    }

    private val model = JapaneseModels.Model("jpn", 3,
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")

    @Test fun missingOrPartialPairCannotStartRecognition() {
        val root = folder.root
        assertFalse(JapaneseModels.ready(root))
        assertFalse(JapaneseModels.verify(root))
        assertTrue(root.listFiles()!!.isEmpty())
        JapaneseModels.install(root, model, "abc".byteInputStream()) {}
        assertEquals("abc", model.file(root).readText())
        assertFalse(JapaneseModels.ready(root))
        JapaneseModels.remove(root)
        assertFalse(model.file(root).exists())
    }

    @Test fun wrongLengthHashOrCancellationPreservesInstalledFile() {
        val root = folder.root
        val target = model.file(root)
        target.parentFile!!.mkdirs()
        target.writeText("old")
        for (value in listOf("ab", "abcd", "bad", "abc")) {
            assertThrows(IllegalStateException::class.java) {
                JapaneseModels.install(root, model, value.byteInputStream()) { check(value != "abc") }
            }
            assertEquals("old", target.readText())
            assertEquals(1, target.parentFile!!.listFiles()!!.size)
        }
        JapaneseModels.install(root, model, "abc".byteInputStream()) {}
        assertEquals("abc", target.readText())
    }
}

package com.heihun.pixivplus.core.imagetranslate

import com.heihun.pixivplus.core.config.ConfigKeys
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NarOcrTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun patchLayoutFitsBudgetInBothDirections() {
        for (w in listOf(8, 44, 1920)) for (h in listOf(8, 123, 1920)) {
            val g = NarOcr.grid(w, h)
            assertTrue(g.rows * g.cols in 1..324)
            assertTrue(g.width in 1..g.cols * 14 && g.height in 1..g.rows * 14)
        }
        assertEquals(NarOcr.Grid(18, 18, 252, 252), NarOcr.grid(100, 100))
    }

    @Test fun vocabularyStopsAtEndAndRetainsRepeatedKana() {
        val chars = listOf("あ", "い")
        assertEquals("ああい", NarOcr.decode(longArrayOf(0, 0, 1, 2, 0), chars))
        assertThrows(IllegalArgumentException::class.java) { NarOcr.decode(longArrayOf(-1), chars) }
    }

    @Test fun fallbackIsOptionalAndSeparatelyRemovable() {
        val root = folder.root
        assertFalse(ConfigKeys.MANGA_NAR.defaultValue)
        assertFalse(NarModels.ready(root))
        assertFalse(NarModels.present(root))
        val vocab = NarModels.vocab.file(root)
        vocab.parentFile!!.mkdirs()
        vocab.writeText("partial")
        assertFalse(NarModels.ready(root))
        assertTrue(NarModels.present(root))
        JapaneseModels.remove(root)
        assertTrue(vocab.exists())
        NarModels.remove(root)
        assertFalse(NarModels.present(root))
        assertTrue(NarModels.graph.size + NarModels.vocab.size <= NarModels.MAX_BYTES)
        assertTrue(JapaneseModels.peakBytes <= 200L * 1024 * 1024)
    }
}

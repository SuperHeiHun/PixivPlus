package com.heihun.pixivplus.core.imagetranslate

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class JapaneseModelsTest {
    @get:Rule val folder = TemporaryFolder()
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

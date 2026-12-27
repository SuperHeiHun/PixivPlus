package com.heihun.pixivplus.core.imagetranslate

import com.heihun.pixivplus.core.config.ConfigKeys
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.RandomAccessFile

class PaddleDetectorTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun singleCharacterExclamationsRequireDetectedText() {
        assertTrue(NarOcr.readable("え！？", true))
        assertFalse(NarOcr.readable("え！？", false))
        assertFalse(NarOcr.readable("！？", true))
        assertFalse(NarOcr.readable("aえ", true))
        assertTrue(NarOcr.readable("ダメ！", false))
    }

    @Test fun bgrPlanesAndAlignedShapes() {
        assertEquals(672 to 960, PaddleDetector.dimensions(720, 1024))
        assertEquals(960 to 32, PaddleDetector.dimensions(1920, 40))
        val f = PaddleDetector.features(intArrayOf(0xff0000ff.toInt(), 0xffff0000.toInt()))
        assertArrayEquals(floatArrayOf(.515f/.229f, -.485f/.229f, -.456f/.224f, -.456f/.224f,
            -.406f/.225f, .594f/.225f), f, .00001f)
    }

    @Test fun restoreHorizontalAndVerticalBoundsClipAtEdgesAndIgnoreNoise() {
        val map = FloatArray(120 * 100)
        fun fill(l: Int, t: Int, w: Int, h: Int, score: Float) {
            for (y in t until t + h) for (x in l until l + w) map[y * 120 + x] = score
        }
        fill(0, 0, 5, 34, .99f)
        fill(76, 95, 44, 5, .9f)
        fill(30, 35, 10, 30, .45f)
        fill(60, 60, 2, 3, 1f)
        val boxes = PaddleDetector.decode(map, 120, 100, 240, 300)
        assertEquals(2, boxes.size)
        assertTrue(boxes.any { it.l == 0 && it.t == 0 && it.h > 102 && it.w > 10 })
        assertTrue(boxes.any { it.r == 240 && it.b == 300 && it.w > 88 && it.h > 15 })
        assertTrue(PaddleDetector.decode(FloatArray(10000) { 1f }, 100, 100, 100, 100).isEmpty())
    }

    @Test fun boundedDetectionCount() {
        val map = FloatArray(160 * 160) { if (it % 16 < 4 && it / 160 % 16 < 4) .95f else 0f }
        assertEquals(40, PaddleDetector.decode(map, 160, 160, 320, 320).size)
    }

    @Test fun manualPackChecksDigestAndDeletesOnlyItsOwnFiles() {
        assertFalse(ConfigKeys.MANGA_DETECT.defaultValue)
        assertEquals(140_885_568L, JapaneseModels.peakBytes)
        val root = folder.root
        val pack = PaddleDetector.pack
        assertFalse(pack.ready(root))
        assertTrue(root.listFiles()!!.isEmpty())
        val file = PaddleDetector.graph.file(root)
        file.parentFile!!.mkdirs()
        RandomAccessFile(file, "rw").use { it.setLength(PaddleDetector.BYTES) }
        assertTrue(pack.ready(root))
        assertFalse(pack.verify(root))
        root.resolve("paddle/det.onnx.part").writeText("partial")
        val other = folder.newFile("other")
        pack.remove(root)
        assertFalse(pack.present(root))
        assertTrue(other.exists())
    }
}

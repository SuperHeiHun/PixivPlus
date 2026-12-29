package com.heihun.pixivplus.core.imagetranslate

import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue
import java.io.DataInputStream
import java.io.File
import com.heihun.pixivplus.core.config.ConfigKey
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.config.ConfigStore

class MangaDetectorTest {
    private fun predictions(vararg rows: FloatArray): FloatArray = FloatArray(rows.size * 6) { i -> rows[i % rows.size][i / rows.size] }
    @Test fun centeredGrayLetterboxPreservesBothDirections() {
        assertEquals(MangaDetector.Letterbox(512, 1024, 256, 0, 1.024), MangaDetector.letterbox(500, 1000))
        assertEquals(MangaDetector.Letterbox(1024, 512, 0, 256, 1.024), MangaDetector.letterbox(1000, 500))
        assertThrows(IllegalArgumentException::class.java) { MangaDetector.letterbox(0, 10) }
    }

    @Test fun stableNmsKeepsClassZeroAndDoesNotMergeNeighbors() {
        val data = predictions(
            floatArrayOf(512f, 512f, 100f, 200f, .9f, .01f),
            floatArrayOf(513f, 513f, 100f, 200f, .8f, .01f),
            floatArrayOf(750f, 512f, 100f, 200f, .7f, .01f),
            floatArrayOf(300f, 300f, 100f, 100f, .1f, .8f))
        assertEquals(listOf(VerticalText.Box(462, 412, 562, 612), VerticalText.Box(700, 412, 800, 612)),
            MangaDetector.decode(data, 4, 1024, 1024))
    }

    @Test fun thresholdMalformedAndOutsideBoxesAreRejected() {
        val data = predictions(
            floatArrayOf(100f, 100f, 20f, 20f, .05f, .01f),
            floatArrayOf(Float.NaN, 100f, 20f, 20f, .9f, .01f),
            floatArrayOf(-100f, -100f, 20f, 20f, .9f, .01f),
            floatArrayOf(100f, 100f, -20f, 20f, .9f, .01f))
        assertTrue(MangaDetector.decode(data, 4, 1024, 1024).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { MangaDetector.decode(FloatArray(6), 2, 100, 100) }
    }

    @Test fun paddingIsRemovedBeforeConvertingToSourcePixels() {
        val data = predictions(floatArrayOf(512f, 512f, 256f, 512f, .9f, .01f))
        assertEquals(listOf(VerticalText.Box(125, 250, 375, 750)), MangaDetector.decode(data, 1, 500, 1000))
    }

    @Test fun fp32WeightsAndCacheVersionArePinned() {
        assertEquals(38_191_707L, MangaDetector.graph.size)
        assertEquals("cddc342a0e1ada5636a30fbf352c7476e8ca276053d95e630ec4aeb537b3a26a", MangaDetector.graph.digest)
        assertEquals(3, DetectorMode.entries.map { it.cacheId }.distinct().size)
        assertTrue(JapaneseModels.peakBytes <= ModelStorage.LIMIT)
    }

    @Test fun explicitChoiceSurvivesMissingModelsAndLegacySettingsMigrate() {
        val store = object : ConfigStore {
            val data = mutableMapOf<String, String>()
            override fun <T> get(key: ConfigKey<T>) = data[key.name]?.let(key.decode) ?: key.defaultValue
            override fun <T> put(key: ConfigKey<T>, value: T) { data[key.name] = key.encode(value) }
            override fun addListener(key: ConfigKey<*>, listener: (Any?) -> Unit) = Unit
            override fun removeListener(listener: (Any?) -> Unit) = Unit
        }
        assertEquals(DetectorMode.NONE, DetectorMode.selected(store))
        store.put(ConfigKeys.MANGA_DETECT, true)
        assertEquals(DetectorMode.PADDLE, DetectorMode.selected(store))
        store.put(ConfigKeys.MANGA_DETECTOR, "D")
        assertEquals(DetectorMode.D, DetectorMode.selected(store))
        val missing = File("build/nonexistent-d-test-root")
        assertEquals(DetectorMode.NONE, DetectorMode.active(missing, store))
        assertEquals(DetectorMode.D, DetectorMode.selected(store))
        store.put(ConfigKeys.MANGA_DETECTOR, "NONE")
        assertEquals(DetectorMode.NONE, DetectorMode.selected(store))
    }

    /** Optional private regression fixtures; never bundles manga or model weights. */
    @Test fun localPcPredictionFixturesMatchOpenCvNmsAndCoordinates() {
        val directory = System.getProperty("plp.d.fixtures")?.let(::File)
        assumeTrue("Private local PC predictions not supplied", directory?.isDirectory == true)
        val files = directory!!.listFiles()!!.filter { it.extension == "bin" }
        assertEquals(54, files.size)
        for (file in files) DataInputStream(file.inputStream().buffered()).use { input ->
            val w = input.readInt(); val h = input.readInt(); val n = input.readInt()
            val values = FloatArray(n * 6) { input.readFloat() }
            val expected = List(input.readInt()) { VerticalText.Box(input.readInt(), input.readInt(), input.readInt(), input.readInt()) }
            assertEquals(file.name, expected, MangaDetector.decode(values, n, w, h))
        }
    }
}

package com.heihun.pixivplus.core.imagetranslate

import com.heihun.pixivplus.core.config.ConfigKeys as K
import com.heihun.pixivplus.core.config.ConfigKey
import com.heihun.pixivplus.core.config.ConfigStore
import org.junit.Assert.*
import org.junit.Test

class ImageServiceTest {
    @Test fun assistRecoversMalformedPageUsingNumberedImageRequests() {
        val formats = mutableListOf<com.heihun.pixivplus.core.translate.OpenAiTranslationPolicy.Format>()
        val result = ImageService.assist(listOf("甲", "乙"), "前文") { payload, format ->
            formats += format
            val page = org.json.JSONObject(payload).getJSONArray("page")
            if (formats.size == 1) """[{"id":0,"text":"好"},{"id":0,"text":"重复"}]"""
            else (0 until page.length()).joinToString("\n") { "#$it:译文${page.getJSONObject(it).getString("text")}" }
        }
        assertEquals(listOf("译文甲", "译文乙"), result)
        assertEquals(3, formats.size)
        assertEquals(com.heihun.pixivplus.core.translate.OpenAiTranslationPolicy.Format.PAGE_JSON, formats.first())
        assertTrue(formats.drop(1).all { it == com.heihun.pixivplus.core.translate.OpenAiTranslationPolicy.Format.PAGE_LINES })
    }

    @Test fun assistPreservesDetailedFailureAndNeverRetriesTransportErrors() {
        var calls = 0
        val error = runCatching {
            ImageService.assist(listOf("甲"), "") { _, _ -> calls++; "[]" }
        }.exceptionOrNull() as ImageIssue
        assertEquals(ImageIssue.Mapping.WRONG_COUNT, error.mapping)
        assertEquals(2, calls)
        calls = 0
        val http = ImageIssue(ImageIssue.Kind.HTTP, 429)
        assertSame(http, runCatching {
            ImageService.assist(listOf("甲"), "") { _, _ -> calls++; throw http }
        }.exceptionOrNull())
        assertEquals(1, calls)
        assertEquals(emptyList<String>(), ImageService.assist(emptyList(), "") { _, _ -> error("must not request") })
    }
    @Test fun standaloneVisionNeedsCompleteConfigurationAndExplicitGrant() {
        val store = object : ConfigStore {
            val data = mutableMapOf<String, String>()
            override fun <T> get(key: ConfigKey<T>) = data[key.name]?.let(key.decode) ?: key.defaultValue
            override fun <T> put(key: ConfigKey<T>, value: T) { data[key.name] = key.encode(value) }
            override fun addListener(key: ConfigKey<*>, listener: (Any?) -> Unit) = Unit
            override fun removeListener(listener: (Any?) -> Unit) = Unit
        }
        store.put(K.VISION_MODE, "DIRECT")
        store.put(K.VISION_CUSTOM, true)
        store.put(K.VISION_BASE, "https://example.org/v1")
        store.put(K.VISION_KEY, "fake")
        assertNull(ImageService.config(store))
        store.put(K.VISION_MODEL, "test")
        assertFalse(ImageService.direct(store))
        store.put(K.VISION_GRANT, ImageService.config(store)!!.id)
        assertTrue(ImageService.direct(store))
        store.put(K.VISION_MODE, "HYBRID")
        assertNull(ImageService.vision(store))
        store.put(K.VISION_GRANT, ImageService.config(store)!!.id)
        assertNotNull(ImageService.vision(store))
        assertFalse(ImageService.direct(store))
        store.put(K.VISION_BASE, "http://example.org/v1")
        assertNull(ImageService.config(store))
    }

    @Test fun uploadIsExplicitAndDeviceOnly() {
        for (key in listOf(K.MANGA_GRANT, K.VISION_GRANT, K.MANGA_TOKEN, K.MANGA_SERVER, K.VISION_KEY, K.VISION_BASE, K.VISION_MODEL)) {
            assertEquals("", key.defaultValue)
            assertTrue(key.name in K.LOCAL_ONLY_NAMES)
        }
        val endpoint = "https://example.org/proxy/v1/image/translate"
        assertEquals(endpoint, ImageService.endpoint("https://example.org/proxy/"))
        assertEquals(endpoint, ImageService.endpoint(endpoint))
        for (url in listOf("", "http://example.org", "https://user@example.org", "https://example.org?q=1",
            "https://example.org#fragment", "https://example.org:65536")) assertNull(ImageService.endpoint(url))
    }

    @Test fun permissionIsScopedToModeEndpointAndModel() {
        fun id(mode: VisionMode, model: String = "m", url: String = "https://example.com") =
            ImageService.Vision(url, model, "key", mode, false).id
        assertEquals(3, VisionMode.entries.map { id(it) }.toSet().size)
        assertNotEquals(id(VisionMode.DIRECT), id(VisionMode.DIRECT, "other"))
        assertNotEquals(id(VisionMode.HYBRID), id(VisionMode.HYBRID, url = "https://example.org"))
    }

    private val item = """{"ids":[],"original":"テスト","translation":"测试","bbox":[10,10,100,250],"direction":"vertical"}"""
    @Test fun visionRecoversMissingColumnsAndSupportsEmptyOcr() {
        fun parse(rows: String, boxes: List<VerticalText.Box>) = VisionPage.parse("""{"regions":[$rows]}""", 1000, 1000, boxes)
        assertEquals("测试", parse(item, emptyList()).single().translated)
        val anchors = listOf(VerticalText.Box(10,10,50,250), VerticalText.Box(60,10,100,250))
        val merged = item.replace("[]", "[0,1]")
        val missing = item.replace("10,10,100,250", "200,10,300,250")
        assertEquals(2, parse("$merged,$missing", anchors).size)
        for (bad in listOf(item, merged.replace("0,1", "0,0"), "$merged,$item", merged.replace("250", "1001"),
            merged.replace("250", "0"), merged.replace("测试", ""))) assertTrue(runCatching { parse(bad, anchors) }.isFailure)
    }

    @Test fun enforceGeometryAndPairedMask() {
        fun read(fields: String) = ImageService.parse("""{"width":100,"height":120,"regions":[$fields]}""", 100, 120)
        val good = """{"x":1,"y":2,"w":10,"h":22,"text":"日本語"}"""
        assertEquals("日本語", read(good).single().text)
        for (bad in listOf(good.replace(":1,", ":-1,"), good.replace(":10,", ":101,"),
            good.replace("日本語", "  "), good.replace("}", ",\"mask\":\"x\"}"), List(41) { good }.joinToString(","))) {
            assertTrue(runCatching { read(bad) }.isFailure)
        }
    }
}

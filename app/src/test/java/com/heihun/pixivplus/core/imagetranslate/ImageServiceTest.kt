package com.heihun.pixivplus.core.imagetranslate

import com.heihun.pixivplus.core.config.ConfigKeys as K
import org.junit.Assert.*
import org.junit.Test

class ImageServiceTest {
    @Test fun uploadIsExplicitAndDeviceOnly() {
        for (key in listOf(K.MANGA_GRANT, K.VISION_GRANT, K.MANGA_TOKEN, K.MANGA_SERVER)) {
            assertEquals("", key.defaultValue)
            assertTrue(key.name in K.LOCAL_ONLY_NAMES)
        }
        val endpoint = "https://example.org/proxy/v1/image/translate"
        assertEquals(endpoint, ImageService.endpoint("https://example.org/proxy/"))
        assertEquals(endpoint, ImageService.endpoint(endpoint))
        for (url in listOf("", "http://example.org", "https://user@example.org", "https://example.org?q=1",
            "https://example.org#fragment", "https://example.org:65536")) assertNull(ImageService.endpoint(url))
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

package com.heihun.pixivplus.core.imagetranslate

import com.heihun.pixivplus.core.imagetranslate.VerticalText.Box
import org.junit.Assert.*
import org.junit.Test

class ArtTextTest {
    @Test fun coloredStrokesWithOutlineAndDetectorOverlap() {
        val pixels = IntArray(160 * 120) { -1 }
        for (x in listOf(30, 49, 68)) for (dy in -1..14) for (dx in -1..14) {
            if (dx in 4..9 && dy in 4..9) continue
            pixels[(50 + dy) * 160 + x + dx] = if (dx in 0..13 && dy in 0..13 &&
                (dx !in 3..10 || dy !in 3..10)) 0xffffaa00.toInt() else 0xff111111.toInt()
        }
        val found = ArtText.candidates(pixels, 160, 120, emptyList())
        assertTrue(found.single().duplicates(Box(30, 50, 82, 64)))
        assertTrue(ArtText.candidates(pixels, 160, 120, found).isEmpty())
        assertTrue(ArtText.candidates(IntArray(160 * 120) { 0xffff8800.toInt() }, 160, 120, emptyList()).isEmpty())
    }

    @Test fun effectIsOptionalAndCaptionStaysInsideOriginal() {
        val raw = """{"regions":[{"original":"ばーん","translation":"砰！","direction":"horizontal","bbox":[100,200,500,350]}]}"""
        fun parse(s: String) = VisionPage.parse(s, 1000, 1000, emptyList()).single()
        assertFalse(parse(raw).effect)
        val effect = parse(raw.replace("{\"original", "{\"sfx\":true,\"original"))
        assertTrue(effect.effect)
        assertEquals(Box(100, 300, 500, 350), ArtText.caption(effect.box))
        assertEquals(Box(20, 0, 30, 120), ArtText.caption(Box(0, 0, 30, 120)))
        assertTrue(ArtText.readable(effect.original))
        assertFalse(ArtText.readable("あ|□"))
    }
}

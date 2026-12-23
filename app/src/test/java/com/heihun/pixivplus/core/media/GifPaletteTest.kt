package com.heihun.pixivplus.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GifPaletteTest {
    @Test fun `skin tones and greys remain exact with a small palette`() {
        val pixels = intArrayOf(0xffe0bd, 0xe0ac69, 0x808080, 0x121212, 0xffffff)
        val result = GifPalette.index(pixels)
        pixels.indices.forEach { assertEquals(pixels[it], result.colors[result.pixels[it]]) }
    }

    @Test fun `adaptive palette improves greyscale over fixed rgb332`() {
        val pixels = IntArray(1024) { i ->
            val level = i % 256
            (level shl 16) or (level shl 8) or level
        } + IntArray(256) { it shl 16 }
        val result = GifPalette.index(pixels)
        var error = 0L
        var oldError = 0L
        pixels.forEachIndexed { i, source ->
            val old = ((source ushr 21 and 7) * 255 / 7 shl 16) or
                ((source ushr 13 and 7) * 255 / 7 shl 8) or ((source ushr 6 and 3) * 255 / 3)
            for (shift in listOf(16, 8, 0)) {
                val value = source ushr shift and 255
                error += kotlin.math.abs(value - (result.colors[result.pixels[i]] ushr shift and 255))
                oldError += kotlin.math.abs(value - (old ushr shift and 255))
            }
        }
        assertTrue(error < oldError / 2)
        assertTrue(result.pixels.all { it in 0..255 })
    }
}

package com.heihun.pixivplus.core.imagetranslate

import org.junit.Assert.*
import org.junit.Test

class VerticalTextTest {
    @Test fun separateColumnsAndIgnoreHorizontalRow() {
        val pixels = IntArray(100 * 100) { -1 }
        fun glyph(x: Int, y: Int) {
            for (i in 0..9) {
                pixels[(y + i) * 100 + x] = 0
                pixels[y * 100 + x + i] = 0
            }
        }
        for (y in listOf(4, 18, 32, 46)) { glyph(1, y); glyph(24, y) }
        for (x in listOf(49, 65, 81)) glyph(x, 70)
        val boxes = VerticalText.columns(pixels, 100, 100)
        assertEquals(2, boxes.size)
        assertEquals(0, boxes.minOf { it.l })
        assertFalse(boxes.first().duplicates(boxes.last()))
        val candidates = VerticalText.candidates(pixels, 100, 100)
        assertTrue(candidates.any { it.w > it.h && it.t <= 70 && it.r >= 91 })
        assertTrue(candidates.any { it.h > it.w && it.l == 0 })
    }

    @Test fun onlySubstantialOverlapIsDuplicate() {
        val box = VerticalText.Box(0, 0, 20, 90)
        assertFalse(box.duplicates(VerticalText.Box(18, 1, 38, 80)))
        assertTrue(box.duplicates(VerticalText.Box(3, 2, 19, 50)))
    }
}

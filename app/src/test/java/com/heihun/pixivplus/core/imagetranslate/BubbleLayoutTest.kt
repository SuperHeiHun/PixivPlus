package com.heihun.pixivplus.core.imagetranslate

import org.junit.Assert.*
import org.junit.Test

class BubbleLayoutTest {
    @Test fun preserveOutlineAndRepairPinkGradient() {
        val src = IntArray(1600) { 0xffffccdd.toInt() + (it / 40 / 2 shl 8) }
        for (y in 0..24) src[y * 40 + 3] = 0xff000000.toInt()
        for (y in 7..33) src[y * 40 + 20] = 0xff000000.toInt()
        val patch = BubbleMask.repair(src, 40, 40)!!
        assertEquals(0, patch.pixels[403])
        assertEquals(0, patch.pixels[412])
        assertTrue((patch.pixels[420] shr 8 and 255) in 205..214)
        assertFalse(patch.dark)
    }

    @Test fun fallbackFollowsDominantColor() {
        val pink = 0xffffccdd.toInt()
        assertEquals(pink to false, BubbleMask.caption(IntArray(500) { if (it < 100) -1 else pink }))
        assertTrue(BubbleMask.caption(IntArray(100) { 0xff202030.toInt() }).second)
    }

    @Test fun balanceWithoutDroppingPunctuation() {
        val text = "一二三！四五".codePoints().toArray()
        val sizes = BubbleLayout.columns(text, 4)
        assertNotEquals(3, sizes.first())
        for (n in 0..80) for (rows in 1..12) {
            val lengths = BubbleLayout.columns(IntArray(n) { '。'.code }, rows)
            assertEquals(n, lengths.sum())
            assertTrue(lengths.all { it in 1..rows })
        }
    }
}

package com.heihun.pixivplus.core.imagetranslate

import org.junit.Assert.*
import org.junit.Test

class MangaTextTest {
    @Test fun strictPageMapping() {
        val a = """{"id":0,"text":"甲"}"""
        val b = """{"id":1,"text":"乙"}"""
        assertEquals(listOf("甲", "乙"), MangaText.parse("[$b,$a]", 2))
        for (bad in listOf("[$b]", "[$a,$a]", "[$a,$b,$b]", "[$a,{}]", "[$a,${b.replace('1','2')}]", "null")) {
            assertNull(MangaText.parse(bad, 2))
        }
    }

    @Test fun onlyInkAndAntialiasPixelsArePainted() {
        for (background in listOf(-1, -16777216, 0xffedf8aa.toInt())) {
            val pixels = IntArray(400) { background }
            for (i in 4..14) pixels[20 * i + 10] = background xor 0xffffff
            val patch = BubbleMask.repair(pixels, 20, 20)!!
            assertEquals(background, patch.pixels[210])
            assertEquals(0, patch.pixels[205])
            assertEquals(background == -16777216, patch.dark)
        }
    }

    @Test fun busyBackgroundIsNotErased() {
        assertNull(BubbleMask.repair(IntArray(400) { if (it % 2 == 0) -1 else -16777216 }, 20, 20))
    }
}

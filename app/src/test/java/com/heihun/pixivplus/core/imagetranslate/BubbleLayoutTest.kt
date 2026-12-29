package com.heihun.pixivplus.core.imagetranslate

import org.junit.Assert.*
import org.junit.Test

class BubbleLayoutTest {
    @Test fun paddingUsesEachAxisWithoutConsumingSmallCrops() {
        assertEquals(4, BubbleLayout.padding(50))
        assertEquals(24, BubbleLayout.padding(400))
        for (length in 5..1920) assertTrue(BubbleLayout.padding(length) * 2 < length)
        assertTrue(BubbleLayout.padding(200) > BubbleLayout.padding(40))
    }

    @Test fun textAreaAvoidsEdgeConnectedOutlineAndKeepsCropCentre() {
        val protected = BooleanArray(40 * 80)
        for (y in 0 until 80) for (x in 0..3) protected[y * 40 + x] = true
        for (y in 65 until 80) for (x in 0 until 40) protected[y * 40 + x] = true
        val area = BubbleMask.textArea(protected, 40, 80)!!
        assertEquals(BubbleMask.Area(4, 0, 40, 65), area)
        for (y in area.top until area.bottom) for (x in area.left until area.right)
            assertFalse(protected[y * 40 + x])
        assertEquals(BubbleMask.Area(0, 0, 40, 80), BubbleMask.textArea(BooleanArray(3200), 40, 80))
        protected[40 * 40 + 20] = true
        assertNull(BubbleMask.textArea(protected, 40, 80))
    }

    @Test fun safeTextAreaMatchesExhaustiveSmallSyntheticShapes() {
        val random = java.util.Random(17)
        repeat(100) {
            val w = 3 + random.nextInt(5); val h = 3 + random.nextInt(5)
            val mask = BooleanArray(w * h) { random.nextInt(6) == 0 }
            var largest = 0
            for (l in 0..w / 2) for (r in w / 2 + 1..w)
                for (t in 0..h / 2) for (b in h / 2 + 1..h) {
                    if ((t until b).all { y -> (l until r).none { x -> mask[y * w + x] } })
                        largest = maxOf(largest, (r - l) * (b - t))
                }
            val actual = BubbleMask.textArea(mask, w, h)
            assertEquals(largest, actual?.let { it.width * it.height } ?: 0)
            if (actual != null) for (y in actual.top until actual.bottom) for (x in actual.left until actual.right)
                assertFalse(mask[y * w + x])
        }
    }
    @Test fun automaticDirectionRespectsLatinAndExplicitParagraphs() {
        assertTrue(BubbleLayout.automaticVertical("你好吗？", true))
        assertFalse(BubbleLayout.automaticVertical("Hello世界", true))
        assertFalse(BubbleLayout.automaticVertical("你好\n再见", true))
        assertFalse(BubbleLayout.automaticVertical("你好", false))
        assertTrue(BubbleLayout.automaticVertical("𠮷野", true))
        assertTrue(BubbleLayout.cornerPunctuation('。'.code))
        assertFalse(BubbleLayout.cornerPunctuation('！'.code))
    }

    @Test fun punctuationRefitNeverExceedsAvailableColumnWidth() {
        for (n in 1..100) for (width in listOf(20, 40, 80)) {
            val g = IntArray(n) { if (it % 5 == 4) '，'.code else '文'.code }
            val largest = (1..20).lastOrNull { (width / it) * (108 / it) >= n } ?: continue
            val (step, sizes) = BubbleLayout.fit(g, 108, largest, 0, width)
            assertTrue(sizes.size * step <= width)
            assertTrue(sizes.all { it * step <= 108 })
            assertEquals(n, sizes.sum())
        }
    }
    @Test fun fitAvoidsLeadingCommaWithinSizeBudget() {
        val g = "一二三四五，六七八九".codePoints().toArray()
        val (step, sizes) = BubbleLayout.fit(g, 108, 20, 16)
        assertEquals(18, step)
        assertEquals(0, BubbleLayout.awkward(g, sizes))
        assertEquals(20, BubbleLayout.fit(g, 108, 20, 17).first)
        assertEquals(20, BubbleLayout.fit(g, 100, 20, 0).first)
    }

    @Test fun verticalQuotesNumbersAndPauses() {
        for (s in listOf("他问「好吗」", "一二12三四", "一二——三四", "一二三……四")) {
            val g = s.codePoints().toArray()
            assertEquals(0, BubbleLayout.awkward(g, BubbleLayout.columns(g, 4)))
        }
        assertEquals("﹁︙︱﹂😀", "“…”".replace("…", "…—").plus("😀").codePoints().toArray()
            .joinToString("") { BubbleLayout.verticalGlyph(it) })
    }

    @Test fun sameBandReadsFromRightWithoutChainingRows() {
        val boxes = listOf(VerticalText.Box(0, 0, 40, 100), VerticalText.Box(60, 20, 100, 120),
            VerticalText.Box(140, 60, 170, 160))
        assertEquals(listOf(1, 0, 2), MangaDialogue.order(boxes))
    }

    @Test fun contextCrossesBlankPagesButNeverGapsOrFuturePages() {
        val history = MangaDialogue()
        history.completed(2, "", "乙")
        assertEquals("", history.before(1))
        history.completed(0, "", "甲")
        assertEquals("乙", history.before(3))
        history.completed(1, history.before(1), "")
        assertEquals("", history.before(2))
        assertEquals("甲\n乙", history.before(3))
        assertEquals("文".repeat(599), MangaDialogue.append("", "😀" + "文".repeat(599)))
    }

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

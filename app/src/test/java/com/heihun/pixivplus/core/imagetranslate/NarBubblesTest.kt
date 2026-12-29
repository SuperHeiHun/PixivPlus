package com.heihun.pixivplus.core.imagetranslate

import com.heihun.pixivplus.core.imagetranslate.VerticalText.Box
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class NarBubblesTest {
    private val black = 0xff000000.toInt()
    private val page = IntArray(240 * 960) { -1 }

    @Test fun shortLeadingColumnCanBeReadBeforeTheBody() {
        val left = Box(10, 50, 74, 149)
        val right = Box(79, 39, 98, 77)
        assertTrue(NarBubbles.lead(left, right, "でも…") { _, _ -> 255 })
        assertFalse(NarBubbles.lead(left, right, "でも…") { x, _ -> if (x == 76) 0 else 255 })
        assertFalse(NarBubbles.lead(left, right, "ごめんね") { _, _ -> 255 })
        assertFalse(NarBubbles.lead(left, right.copy(b = 118), "でも") { _, _ -> 255 })
        assertFalse(NarBubbles.lead(left, right.copy(t = 5, b = 43), "でも") { _, _ -> 255 })
    }

    @Test fun adaptiveMarginsScaleWithThePage() {
        assertEquals(4, NarOcr.padding(40, 120, 960))
        assertEquals(6, NarOcr.padding(40, 300, 960))
        assertEquals(6, NarOcr.padding(300, 40, 960))
        assertEquals(20, NarOcr.padding(100, 260, 960))
        assertEquals(40, NarOcr.padding(200, 520, 1920))
    }

    @Test fun normalKanaAndSingleRepeatsAvoidAnotherInference() {
        for (s in listOf("そうだね", "いっいやいや", "ちょっとっっ!")) {
            assertEquals(s, NarOcr.refine(s) { error("unexpected retry") })
        }
    }

    @Test fun repeatedKanaRetryRejectsTruncationAndUnchangedNoise() {
        val s = "そんワワケないジャンっっ?"
        val better = "そんなワケないジャン…っ?"
        assertEquals(better, NarOcr.refine(s) { better })
        assertEquals(s, NarOcr.refine(s) { "そんなワケ" })
        assertEquals(s, NarOcr.refine(s) { s.replace('ワ','ウ') })
        assertEquals(s, NarOcr.refine(s) { null })
    }
    private fun fill(box: Box, color: Int) {
        for (y in box.t until box.b) page.fill(color, y * 240 + box.l, y * 240 + box.r)
    }

    @Test fun neighboringColumnsRespectPanelBorders() {
        val lines = listOf(Box(100, 100, 122, 175), Box(129, 102, 150, 181))
        assertEquals(listOf(Box(100, 100, 150, 181)), NarBubbles.group(page, 240, 960, lines))
        fill(Box(125, 90, 126, 200), black)
        assertEquals(lines, NarBubbles.group(page, 240, 960, lines))
    }

    @Test fun joinsBrokenVerticalRunUnlessSeparatedByInk() {
        val lines = listOf(Box(12, 8, 32, 48), Box(12, 56, 32, 92))
        assertEquals(listOf(Box(12, 8, 32, 92)), NarBubbles.group(page, 240, 960, lines))
        fill(Box(10, 50, 35, 52), black)
        assertEquals(lines, NarBubbles.group(page, 240, 960, lines))
    }

    @Test fun recoversEnclosedShortRunOnly() {
        fill(Box(46, 90, 85, 164), black)
        fill(Box(48, 92, 83, 162), -1)
        for (i in 0..3) fill(Box(60, 105 + i * 12, 70, 109 + i * 12), black)
        assertEquals(listOf(Box(58, 103, 72, 147)), NarBubbles.group(page, 240, 960, emptyList()))
        fill(Box(45, 100, 50, 120), -1)
        assertTrue(NarBubbles.group(page, 240, 960, emptyList()).isEmpty())
    }

    @Test fun splitOffsetInkInsideOneBubble() {
        fill(Box(20, 20, 150, 200), black)
        fill(Box(22, 22, 148, 198), -1)
        fill(Box(110, 55, 122, 93), black)
        fill(Box(55, 112, 70, 170), black)
        val result = NarBubbles.group(page, 240, 960, listOf(Box(54, 54, 123, 171)))
        assertEquals(listOf(Box(108, 53, 124, 95), Box(53, 110, 72, 172)), result)
    }

    @Test fun dualScaleKeepsOneCopyAndCapsWork() {
        val a = Box(5, 5, 30, 80)
        val b = Box(90, 5, 130, 60)
        assertEquals(listOf(a, b), PaddleDetector.merge(listOf(a), listOf(a.copy(l = 6), b)))
        assertEquals(40, PaddleDetector.merge(emptyList(), List(50) { Box(it * 10, 0, it * 10 + 9, 30) }).size)
        assertEquals(896 to 1280, PaddleDetector.dimensions(720, 1024, 1280))
    }

    @Test fun googleRestoresDuplicatesAcrossBatches() {
        val lines = List(26) { "あ$it" } + listOf("あ0", "あ25")
        val sizes = mutableListOf<Int>()
        val result = MangaText.batch(lines) { batch ->
            sizes.add(batch.size)
            JSONArray(batch.map { "译$it" }).toString()
        }
        assertEquals(listOf(24, 2), sizes)
        assertEquals(lines.map { "译$it" }, result)
    }

    @Test fun badBatchCannotShiftTextBetweenBoxes() {
        for (raw in listOf("[]", "[1,2]", "[\"甲\",null]", "[\"甲\",\" \" ]", "<html>")) {
            val error = runCatching { MangaText.batch(listOf("a", "b")) { raw } }.exceptionOrNull()
            assertEquals(ImageIssue.Kind.RESPONSE, (error as ImageIssue).kind)
        }
    }
}

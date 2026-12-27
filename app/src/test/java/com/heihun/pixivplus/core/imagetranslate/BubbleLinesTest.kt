package com.heihun.pixivplus.core.imagetranslate

import com.heihun.pixivplus.core.imagetranslate.VerticalText.Box
import org.junit.Assert.*
import org.junit.Test

class BubbleLinesTest {
    private val lines = listOf(Box(60, 10, 74, 108), Box(14, 11, 28, 65), Box(37, 12, 51, 89))

    @Test fun reconnectShortColumnsRegardlessOfDetectionOrder() {
        val group = BubbleLines.group(lines, 240, 240) { _, _ -> 0xffffcdde.toInt() }.single()
        assertEquals(listOf(0, 2, 1), group.indices)
        assertTrue(group.vertical)
    }

    @Test fun preserveSeparateBubblesAcrossOutline() {
        val groups = BubbleLines.group(lines, 240, 240) { x, _ -> if (x == 55) 0 else -1 }
        assertEquals(listOf(listOf(0), listOf(2, 1)), groups.map { it.indices })
    }

    @Test fun darkHorizontalBackgroundAllowsIsolatedNoise() {
        val groups = BubbleLines.group(lines.map { Box(it.t, it.l, it.b, it.r) }, 240, 240) { x, _ -> if (x == 50) -1 else 0 }
        assertEquals(listOf(1, 2, 0), groups.single().indices)
        assertFalse(groups.single().vertical)
    }
}

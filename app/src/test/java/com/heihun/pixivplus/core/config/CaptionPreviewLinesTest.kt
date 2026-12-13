package com.heihun.pixivplus.core.config

import org.junit.Assert.*
import org.junit.Test

class CaptionPreviewLinesTest {
    @Test fun `preview defaults to five lines`() {
        assertEquals("5", ConfigKeys.CAPTION_COLLAPSE_LINES.defaultValue)
        assertEquals(5, CaptionPreviewLines.DEFAULT)
    }

    @Test fun `valid settings include both boundaries and normalize whitespace`() {
        assertEquals(1, CaptionPreviewLines.parse("1"))
        assertEquals(100, CaptionPreviewLines.parse("100"))
        assertEquals("12", ConfigKeys.CAPTION_COLLAPSE_LINES.decode(" 012 "))
        assertEquals("12", ConfigKeys.CAPTION_COLLAPSE_LINES.encode("12"))
    }

    @Test fun `invalid user input is rejected and persisted values fall back`() {
        for (raw in listOf("", " ", "0", "-1", "101", "5.5", "five", "2147483648", "999999999999999999999")) {
            assertNull(raw, CaptionPreviewLines.parse(raw))
            assertEquals(raw, 5, CaptionPreviewLines.resolve(raw))
            assertEquals(raw, "5", ConfigKeys.CAPTION_COLLAPSE_LINES.decode(raw))
            assertEquals(raw, "5", ConfigKeys.CAPTION_COLLAPSE_LINES.encode(raw))
        }
    }

    @Test fun `preview line count is portable while log directory stays local`() {
        assertFalse(ConfigKeys.LOCAL_ONLY_NAMES.contains(ConfigKeys.CAPTION_COLLAPSE_LINES.name))
        assertTrue(ConfigKeys.LOCAL_ONLY_NAMES.contains(ConfigKeys.LOG_SAVE_FOLDER_URI.name))
        assertEquals("", ConfigKeys.LOG_SAVE_FOLDER_URI.defaultValue)
    }
}

package com.heihun.pixivplus.core.log

import org.junit.Assert.*
import org.junit.Test

class LogExportPolicyTest {
    @Test fun `default directory uses the public download log folder`() {
        assertEquals("Download/pixivplus/log/", LogExportPolicy.RELATIVE_DIRECTORY)
        assertEquals("pixivplus/log", LogExporter.DIRECTORY_NAME)
        assertEquals("/sdcard/Download/pixivplus/log", LogExportPolicy.DEFAULT_LOCATION)
    }

    @Test fun `safe prefixes are accepted`() {
        for (prefix in listOf("log", "PixivPlus", "log-12_3", "a".repeat(64))) LogExportPolicy.requirePrefix(prefix)
    }

    @Test fun `prefixes cannot escape or inject paths`() {
        for (prefix in listOf("", "../log", "/log", "a/b", "a\\b", ".", "..", "a\n", "a\u0000", "a".repeat(65))) {
            try {
                LogExportPolicy.requirePrefix(prefix)
                fail("Accepted unsafe prefix: $prefix")
            } catch (_: IllegalArgumentException) { }
        }
    }
}

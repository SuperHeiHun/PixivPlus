package com.heihun.pixivplus.ui.panel

import com.heihun.pixivplus.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale

class ModuleBuildLabelTest {
    @Test fun buildDateUsesRequestedFormat() {
        val date = BuildConfig.BUILD_DATE
        assertTrue(date.matches(Regex("\\d{4}-\\d{2}-\\d{2}_([01]\\d|2[0-3]):[0-5]\\d:[0-5]\\d")))
        val format = SimpleDateFormat("yyyy-MM-dd_HH:mm:ss", Locale.ROOT).apply { isLenient = false }
        assertEquals(date, format.format(format.parse(date)!!))
    }

    @Test fun sharedLabelPreservesFingerprintAndAddsBuildDate() {
        assertEquals("${BuildConfig.BUILD_FINGERPRINT}\n${BuildConfig.BUILD_DATE}", DiagnosticsPanel.moduleBuildLabel())
    }
}

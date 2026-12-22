package com.heihun.pixivplus.feature.imageviewer

import org.junit.Assert.*
import org.junit.Test

class ImageViewerPolicyTest {
    @Test fun `zoom is finite and bounded`() {
        assertEquals("5.0", ImageViewerPolicy.normalize("NaN"))
        assertEquals("5.0", ImageViewerPolicy.normalize("Infinity"))
        assertEquals("5.0", ImageViewerPolicy.normalize("invalid"))
        assertEquals("2.0", ImageViewerPolicy.normalize("1"))
        assertEquals("20.0", ImageViewerPolicy.normalize("30"))
        assertEquals("7.5", ImageViewerPolicy.normalize("7.5"))
    }
    @Test fun `master off never loads`() {
        assertFalse(ImageViewerPolicy.autoLoad(false, true, true, true, false))
        assertFalse(ImageViewerPolicy.autoLoad(false, true, true, false, true))
    }
    @Test fun `network permissions are independent`() {
        assertTrue(ImageViewerPolicy.autoLoad(true, true, false, true, false))
        assertFalse(ImageViewerPolicy.autoLoad(true, true, false, false, true))
        assertTrue(ImageViewerPolicy.autoLoad(true, false, true, false, true))
        assertFalse(ImageViewerPolicy.autoLoad(true, false, true, true, false))
        assertFalse(ImageViewerPolicy.autoLoad(true, true, true, false, false))
    }
}

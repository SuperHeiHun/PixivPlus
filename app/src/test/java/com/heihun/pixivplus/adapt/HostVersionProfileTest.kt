package com.heihun.pixivplus.adapt

import org.junit.Assert.*
import org.junit.Test

class HostVersionProfileTest {
    @Test fun legacyContractIsRetained() {
        val profile = HostVersionProfile.forHost("6.192.1", 67458)!!
        assertEquals("qh5", profile.menuClass)
        assertEquals("p", profile.menuChanged)
        assertEquals("l", profile.visibleItems)
        assertEquals("q17", profile.zoomController)
        assertEquals("d", profile.imageLoadedMethod)
        assertEquals("xd0", profile.detailBase)
        assertEquals("i", profile.detailPagerField)
        assertTrue(profile.workBindings.isEmpty())
        assertEquals("f", profile.caption.entity)
        assertEquals("c", profile.caption.render)
        assertFalse(profile.caption.renderHasTranslationFlag)
        assertEquals("a44", profile.copyId.fragment)
        assertEquals("L", profile.copyId.illustField)
        assertEquals("s", profile.copyId.authorTarget)
        assertFalse(profile.copyId.authorFromAdapter)
        assertEquals("q", profile.copyId.novelTarget)
    }

    @Test fun newContractUsesVerifiedNames() {
        val profile = HostVersionProfile.forHost("6.208.0", 71335)!!
        assertEquals("aq5", profile.menuClass)
        assertEquals("r", profile.menuChanged)
        assertEquals("n", profile.visibleItems)
        assertEquals("zh7", profile.zoomController)
        assertEquals("vf4", profile.imageLoaded)
        assertEquals("c", profile.imageLoadedMethod)
        assertEquals("if0", profile.detailBase)
        assertEquals("h", profile.detailPagerField)
        val illust = profile.workBindings.single { it.workType == "ILLUST" }
        assertEquals("h", illust.method)
        assertEquals(listOf("bk7", "xg", "jp.pxv.android.feature.component.translation.TranslationDisplay"), illust.parameters)
        val novel = profile.workBindings.single { it.workType == "NOVEL" }
        assertEquals("jp.pxv.android.feature.novelviewer.noveltext.NovelTextActivity", novel.owner)
        assertEquals("D", novel.method)
        assertEquals(listOf("gm7"), novel.parameters)
        assertEquals("l", profile.caption.entity)
        assertEquals("k", profile.caption.binding)
        assertEquals("f", profile.caption.text)
        assertEquals("b", profile.caption.render)
        assertTrue(profile.caption.renderHasTranslationFlag)
        assertEquals("u94", profile.copyId.fragment)
        assertEquals("K", profile.copyId.illustField)
        assertEquals("t", profile.copyId.toolbarField)
        assertEquals("g0", profile.copyId.refreshMethod)
        assertEquals("r", profile.copyId.authorTarget)
        assertTrue(profile.copyId.authorFromAdapter)
        assertEquals("p", profile.copyId.novelTarget)
    }

    @Test fun unknownAndMismatchedBuildsDoNotReuseObfuscatedContracts() {
        assertNull(HostVersionProfile.forHost("6.208.0", 67458))
        assertNull(HostVersionProfile.forHost("6.192.1", 71335))
        assertNull(HostVersionProfile.forHost("6.208.1", 71335))
        assertNull(HostVersionProfile.forHost("unknown", 0))
    }
}

package com.heihun.pixivplus.adapt

import org.junit.Assert.*
import org.junit.Test

class HostUiContractTest {
    @Test fun `legacy badge keeps semantic fields and original holder`() {
        val c = HostUiContract.forHost("6.192.1", 67458)!!
        assertEquals("jp.pxv.android.domain.commonentity.PixivIllust", c.illustClass)
        assertEquals("xRestrict", c.restrictionField)
        assertEquals("illustAiType", c.aiField)
        assertEquals("h54", c.rankingHolder)
        assertEquals("ke0", c.coverBase)
    }

    @Test fun `new badge fields match the actual model not adjacent integer fields`() {
        val c = HostUiContract.forHost("6.208.0", 71335)!!
        assertEquals("bk7", c.illustClass)
        assertEquals("q", c.restrictionField)
        assertEquals("x", c.aiField)
        assertEquals("fb4", c.rankingHolder)
        assertEquals("tf0", c.coverBase)
    }

    @Test fun `legacy reconnect keeps the original native refresh`() {
        val c = HostUiContract.forHost("6.192.1", 67458)!!
        assertEquals("a44", c.detailFragment)
        assertEquals("L", c.workField)
        assertNull(c.workIdField)
        assertEquals("o", c.toolbarField)
        assertEquals("B", c.menuUpdate)
        assertEquals("d87", c.refreshOwner)
        assertEquals("n", c.refresh)
    }

    @Test fun `new reconnect uses refresh not layout reset or menu update`() {
        val c = HostUiContract.forHost("6.208.0", 71335)!!
        assertEquals("u94", c.detailFragment)
        assertEquals("K", c.workField)
        assertEquals("a", c.workIdField)
        assertEquals("t", c.toolbarField)
        assertEquals("g0", c.menuUpdate)
        assertEquals("dq7", c.refreshOwner)
        assertEquals("H", c.refresh)
        assertNotEquals("J", c.refresh)
        assertNotEquals(c.menuUpdate, c.refresh)
    }

    @Test fun `navigation contracts retain only the verified toolbar and nav button`() {
        for ((version, code) in listOf("6.192.1" to 67458L, "6.208.0" to 71335L)) {
            val c = HostUiContract.forHost(version, code)!!
            assertEquals("tool_bar", c.toolbarResource)
            assertEquals("getNavButtonView", c.navigationGetter)
            assertEquals("d", c.navigationField)
        }
    }

    @Test fun `crossed and unknown versions never reuse UI obfuscation contracts`() {
        assertNull(HostUiContract.forHost("6.208.0", 67458))
        assertNull(HostUiContract.forHost("6.192.1", 71335))
        assertNull(HostUiContract.forHost("6.208.1", 71335))
        assertNull(HostUiContract.forHost("", 0))
    }
}

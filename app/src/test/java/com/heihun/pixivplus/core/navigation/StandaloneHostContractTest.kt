package com.heihun.pixivplus.core.navigation

import org.junit.Assert.*
import org.junit.Test

class StandaloneHostContractTest {
    private fun shell(pkg: String = AuthorBlacklistEntryPolicy.HOST, name: String = AuthorBlacklistEntryPolicy.STUB,
        exported: Boolean = false, enabled: Boolean = true, mode: Int = 0,
        process: String? = AuthorBlacklistEntryPolicy.HOST, permission: String? = null) =
        StandaloneHostContract.acceptsShell(pkg, name, exported, enabled, mode, process, permission)

    @Test fun exactVersionsOnly() {
        assertTrue(StandaloneHostContract.supports("6.192.1", 67458))
        assertTrue(StandaloneHostContract.supports("6.208.0", 71335))
        assertFalse(StandaloneHostContract.supports("6.208.0", 67458))
        assertFalse(StandaloneHostContract.supports("6.192.1", 71335))
        assertFalse(StandaloneHostContract.supports("6.208.1", 71335))
    }
    @Test fun exactInternalStandardShellIsAccepted() { assertTrue(shell()) }
    @Test fun exportedDisabledOrSpecialLaunchModesAreRejected() {
        assertFalse(shell(exported = true)); assertFalse(shell(enabled = false))
        for (mode in 1..4) assertFalse(shell(mode = mode))
    }
    @Test fun differentComponentProcessOrPermissionIsRejected() {
        assertFalse(shell(pkg = "other")); assertFalse(shell(name = "other"))
        assertFalse(shell(process = "jp.pxv.android:other")); assertFalse(shell(process = null))
        assertFalse(shell(permission = "restricted"))
    }
    @Test fun ordinaryAboutPageAndMixedMarkersStayNativeForBothEntryModes() {
        val p = AuthorBlacklistEntryPolicy
        for (image in listOf(false, true)) {
            val action = if (image) p.IMAGE_ACTION else p.ACTION
            val marker = if (image) p.IMAGE_MARKER else p.MARKER
            assertTrue(p.matches(p.STUB, p.HOST, p.STUB, action, { marker }, false, false, image))
            assertFalse(p.matches(p.STUB, p.HOST, p.STUB, null, { marker }, false, false, image))
            assertFalse(p.matches(p.STUB, p.HOST, p.STUB, action,
                { if (image) p.MARKER else p.IMAGE_MARKER }, false, false, image))
        }
    }
}

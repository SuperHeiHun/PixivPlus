package com.heihun.pixivplus.core.navigation

import org.junit.Assert.*
import org.junit.Test

class AuthorBlacklistEntryPolicyTest {
    @Test fun imageActivityRequiresItsOwnActionAndMarker() {
        val p = AuthorBlacklistEntryPolicy
        fun image(action: String, marker: String) = p.matches(p.STUB, p.HOST, p.STUB, action,
            { marker }, false, false, image = true)
        org.junit.Assert.assertTrue(image(p.IMAGE_ACTION, p.IMAGE_MARKER))
        org.junit.Assert.assertFalse(image(p.ACTION, p.IMAGE_MARKER))
        org.junit.Assert.assertFalse(image(p.IMAGE_ACTION, p.MARKER))
    }
    private fun accepts(className: String? = AuthorBlacklistEntryPolicy.STUB,
        componentPackage: String? = AuthorBlacklistEntryPolicy.HOST,
        componentClass: String? = AuthorBlacklistEntryPolicy.STUB,
        action: String? = AuthorBlacklistEntryPolicy.ACTION,
        marker: String? = AuthorBlacklistEntryPolicy.MARKER,
        hasData: Boolean = false, hasSelector: Boolean = false) =
        AuthorBlacklistEntryPolicy.matches(className, componentPackage, componentClass, action, { marker }, hasData, hasSelector)

    @Test fun exactMarkedInternalEntryIsAccepted() { assertTrue(accepts()) }
    @Test fun ordinaryHostAboutActivityIsNotReplaced() { assertFalse(accepts(action = null, marker = null)) }
    @Test fun unrelatedActivitiesAndPackagesAreNotReplaced() {
        assertFalse(accepts(className = "jp.pxv.android.MainActivity"))
        assertFalse(accepts(componentClass = "jp.pxv.android.feature.userprofile.activity.UserProfileActivity"))
        assertFalse(accepts(componentPackage = "com.example.other"))
    }
    @Test fun missingOrDifferentMarkersAreRejected() {
        assertFalse(accepts(marker = null)); assertFalse(accepts(marker = "other"))
        assertFalse(accepts(action = "android.intent.action.VIEW"))
    }
    @Test fun implicitRedirectedOrDataIntentsAreRejected() {
        assertFalse(accepts(componentClass = null)); assertFalse(accepts(componentPackage = null))
        assertFalse(accepts(hasSelector = true)); assertFalse(accepts(hasData = true))
    }
    @Test fun savedMarkedIntentRemainsValidForActivityRecreation() {
        // 标记不依赖一次性内存 nonce，旋转/进程恢复仍创建黑名单页而不是原宿主关于页。
        repeat(3) { assertTrue(accepts()) }
    }

    @Test fun unrelatedHostIntentsNeverDeserializeExtras() {
        var reads = 0
        fun unreadable(): String? { reads++; throw IllegalArgumentException("host Parcelable needs its classloader") }
        val p = AuthorBlacklistEntryPolicy
        assertFalse(p.matches("jp.pxv.android.MainActivity", p.HOST, "jp.pxv.android.MainActivity", null, ::unreadable, false, false))
        assertFalse(p.matches(p.STUB, p.HOST, p.STUB, null, ::unreadable, false, false))
        assertFalse(p.matches(p.STUB, p.HOST, p.STUB, p.ACTION, ::unreadable, true, false))
        assertFalse(p.matches(p.STUB, p.HOST, p.STUB, p.ACTION, ::unreadable, false, true))
        assertEquals(0, reads)
    }

    @Test fun malformedMarkedExtrasFailClosedWithoutThrowing() {
        val p = AuthorBlacklistEntryPolicy
        assertFalse(p.matches(p.STUB, p.HOST, p.STUB, p.ACTION, { throw IllegalArgumentException("bad parcel") }, false, false))
    }

    @Test fun exactEntryReadsMarkerOnce() {
        val p = AuthorBlacklistEntryPolicy
        var reads = 0
        assertTrue(p.matches(p.STUB, p.HOST, p.STUB, p.ACTION, { reads++; p.MARKER }, false, false))
        assertEquals(1, reads)
    }
}

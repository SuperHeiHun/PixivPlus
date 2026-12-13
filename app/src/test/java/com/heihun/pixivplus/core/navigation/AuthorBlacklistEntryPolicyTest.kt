package com.heihun.pixivplus.core.navigation

import org.junit.Assert.*
import org.junit.Test

class AuthorBlacklistEntryPolicyTest {
    private fun accepts(className: String? = AuthorBlacklistEntryPolicy.STUB,
        componentPackage: String? = AuthorBlacklistEntryPolicy.HOST,
        componentClass: String? = AuthorBlacklistEntryPolicy.STUB,
        action: String? = AuthorBlacklistEntryPolicy.ACTION,
        marker: String? = AuthorBlacklistEntryPolicy.MARKER,
        hasData: Boolean = false, hasSelector: Boolean = false) =
        AuthorBlacklistEntryPolicy.matches(className, componentPackage, componentClass, action, marker, hasData, hasSelector)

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
        // 标记不依赖一次性内存 nonce，旋转／进程恢复仍创建黑名单页而不是原宿主关于页。
        repeat(3) { assertTrue(accepts()) }
    }
}

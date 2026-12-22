package com.heihun.pixivplus.feature.authorprofile

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthorProfileLayoutPolicyTest {
    @Test fun `only common header adapter holder receives restored section`() {
        assertTrue(AuthorProfileLayoutPolicy.isProfileHeader(0, 0, "defpackage.cja"))
        assertTrue(AuthorProfileLayoutPolicy.isProfileHeader(0, 0, "cja"))
        assertFalse(AuthorProfileLayoutPolicy.isProfileHeader(1, 0, "defpackage.cja"))
        assertFalse(AuthorProfileLayoutPolicy.isProfileHeader(0, 1, "defpackage.cja"))
        assertFalse(AuthorProfileLayoutPolicy.isProfileHeader(0, 0, "defpackage.cia"))
    }
}

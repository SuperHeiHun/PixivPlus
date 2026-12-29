package com.heihun.pixivplus.feature.authorprofile

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthorProfileLayoutPolicyTest {
    @Test fun `new header must belong to the selected version and exact position and type`() {
        assertTrue(AuthorProfileLayoutPolicy.isProfileHeader(0, 0, "l9b", "l9b"))
        assertFalse(AuthorProfileLayoutPolicy.isProfileHeader(0, 0, "cja", "l9b"))
        assertFalse(AuthorProfileLayoutPolicy.isProfileHeader(0, 0, "l9b"))
        assertFalse(AuthorProfileLayoutPolicy.isProfileHeader(1, 0, "l9b", "l9b"))
        assertFalse(AuthorProfileLayoutPolicy.isProfileHeader(0, 1, "l9b", "l9b"))
        assertFalse(AuthorProfileLayoutPolicy.isProfileHeader(0, 0, "other.l9b", "l9b"))
    }
    @Test fun `only common header adapter holder receives restored section`() {
        assertTrue(AuthorProfileLayoutPolicy.isProfileHeader(0, 0, "defpackage.cja"))
        assertTrue(AuthorProfileLayoutPolicy.isProfileHeader(0, 0, "cja"))
        assertFalse(AuthorProfileLayoutPolicy.isProfileHeader(1, 0, "defpackage.cja"))
        assertFalse(AuthorProfileLayoutPolicy.isProfileHeader(0, 1, "defpackage.cja"))
        assertFalse(AuthorProfileLayoutPolicy.isProfileHeader(0, 0, "defpackage.cia"))
    }
}

package com.heihun.pixivplus.feature.authorprofile

import org.junit.Assert.*
import org.junit.Test

class AuthorProfileHostContractTest {
    private val legacy = AuthorProfileHostContract.forHost("6.192.1", 67458)!!
    private val current = AuthorProfileHostContract.forHost("6.208.0", 71335)!!

    @Test fun `old and new pages use separate binding adapter and header contracts`() {
        assertEquals(listOf("l", "tia", "cja", "qn9", "int"),
            listOf(legacy.bindingGetter, legacy.adapter, legacy.headerHolder, legacy.bioUpdater, legacy.bioVariantType))
        assertEquals(listOf("m", "c9b", "l9b", "h8a", "byte"),
            listOf(current.bindingGetter, current.adapter, current.headerHolder, current.bioUpdater, current.bioVariantType))
        assertEquals("jp.pxv.android.domain.commonentity.PixivUser", legacy.userClass)
        assertEquals("oo7", current.userClass)
        assertEquals("comment", legacy.commentField)
        assertEquals("d", current.commentField)
    }

    @Test fun `unknown or crossed host versions are rejected`() {
        assertNull(AuthorProfileHostContract.forHost("6.208.0", 67458))
        assertNull(AuthorProfileHostContract.forHost("6.192.1", 71335))
        assertNull(AuthorProfileHostContract.forHost("6.208.1", 71335))
    }

    @Test fun `new user constructor includes fetchedAt and all nullable flags`() {
        assertEquals(listOf("a", "b", "c", "d", "e", "f", "g", "h", "i", "j"), current.userFields)
        assertEquals(listOf("long", "java.lang.String", "java.lang.String", "java.lang.String", "fn7",
            "boolean", "java.lang.Boolean", "boolean", "java.util.List", "long"), current.userParameters)
        assertEquals(9, legacy.userParameters.size)
        assertFalse(current.matchesUserConstructor(current.userParameters.dropLast(1)))
        assertFalse(current.matchesUserConstructor(current.userParameters.map { if (it == "long") "int" else it }))
    }

    @Test fun `updater variant requires the exact boxed primitive type`() {
        assertTrue(legacy.isBioVariant(1))
        assertTrue(current.isBioVariant(1.toByte()))
        assertFalse(legacy.isBioVariant(1.toByte()))
        assertFalse(current.isBioVariant(1))
        assertFalse(current.isBioVariant(0.toByte()))
        assertFalse(current.isBioVariant(2.toByte()))
        assertFalse(current.isBioVariant("1"))
        assertFalse(current.isBioVariant(null))
    }

    @Test fun `new copy changes only comment and preserves fetchedAt nullable data and identities`() {
        val avatar = Avatar()
        val restrictions = listOf("synthetic-rule")
        val source = User(42L, "name", null, null, avatar, true, null, false, restrictions, 987654321L)
        val contract = current.copy(userClass = User::class.java.name,
            userParameters = current.userParameters.map { if (it == "fn7") Avatar::class.java.name else it })
        val result = contract.copyUserWithComment(source, "restored bio") as User
        assertNotSame(source, result)
        assertEquals(42L, result.a)
        assertEquals("name", result.b)
        assertNull(result.c)
        assertEquals("restored bio", result.d)
        assertSame(avatar, result.e)
        assertTrue(result.f)
        assertNull(result.g)
        assertFalse(result.h)
        assertSame(restrictions, result.i)
        assertEquals(987654321L, result.j)
        assertNull(source.d)
    }

    @Test fun `legacy copy retains all original fields without adding fetchedAt`() {
        val avatar = Avatar()
        val source = LegacyUser(99L, "old", "account", "", avatar, false, true, true, null)
        val contract = legacy.copy(userClass = LegacyUser::class.java.name,
            userParameters = legacy.userParameters.map { if (it.endsWith("PixivProfileImageUrls")) Avatar::class.java.name else it })
        val result = contract.copyUserWithComment(source, "legacy bio") as LegacyUser
        assertEquals(source.id, result.id)
        assertEquals(source.name, result.name)
        assertEquals(source.account, result.account)
        assertEquals("legacy bio", result.comment)
        assertSame(avatar, result.profileImageUrls)
        assertFalse(result.isFollowed)
        assertEquals(true, result.isAccessBlockingUser)
        assertTrue(result.isAcceptRequest)
        assertNull(result.restrictionAttributes)
        assertEquals("", source.comment)
    }

    @Test fun `copy rejects wrong classes fields and constructor signatures without mutation`() {
        val source = User(1, "name", null, null, Avatar(), false, false, true, emptyList(), 7)
        assertNull(current.copyUserWithComment(source, "bio"))
        val contract = current.copy(userClass = User::class.java.name,
            userParameters = current.userParameters.map { if (it == "fn7") Avatar::class.java.name else it })
        assertNull(contract.copy(userFields = contract.userFields.map { if (it == "j") "missing" else it })
            .copyUserWithComment(source, "bio"))
        assertNull(contract.copy(userParameters = contract.userParameters.dropLast(1)).copyUserWithComment(source, "bio"))
        assertNull(source.d)
        assertEquals(7L, source.j)
    }

    private class Avatar
    private class User(val a: Long, val b: String, val c: String?, val d: String?, val e: Avatar,
        val f: Boolean, val g: Boolean?, val h: Boolean, val i: List<String>?, val j: Long)
    private class LegacyUser(val id: Long, val name: String, val account: String?, val comment: String?,
        val profileImageUrls: Avatar, val isFollowed: Boolean, val isAccessBlockingUser: Boolean?,
        val isAcceptRequest: Boolean, val restrictionAttributes: List<String>?)
}

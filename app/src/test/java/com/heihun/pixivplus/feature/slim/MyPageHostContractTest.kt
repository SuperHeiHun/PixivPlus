package com.heihun.pixivplus.feature.slim

import org.junit.Assert.*
import org.junit.Test

class MyPageHostContractTest {
    @Test fun legacyContractRemainsSeparate() {
        val contract = MyPageHostContract.forHost("6.192.1", 67458)!!
        assertEquals("qw1", contract.owner)
        assertEquals("g", contract.root.name)
        assertEquals(listOf("jl5", "hu5", "hk3", "jb8", "yl3", "int"), contract.root.parameters)
        assertEquals("h", contract.row.name)
        assertEquals("j", contract.premium.name)
        assertEquals("getUser", contract.userGetter)
        assertEquals("mq0", contract.buttonOwner)
        assertEquals("c22", contract.contentOwner)
        assertEquals("g", contract.contentField)
        assertEquals("f3", contract.uploadAction)
        assertEquals(20, contract.uploadVariant)
        assertEquals("int", contract.variantType)
    }

    @Test fun currentContractUsesActualMyPageCallChainNotMixedClassSimilarity() {
        val contract = MyPageHostContract.forHost("6.208.0", 71335)!!
        assertEquals("l3a", contract.owner)
        assertEquals("e", contract.root.name)
        assertEquals(listOf("dt5", "ea6", "yp3", "wv8", "lr3", "int"), contract.root.parameters)
        assertEquals("f", contract.row.name)
        assertEquals(listOf("dt5", "java.lang.Integer", "java.lang.String", "wp3", "tg1", "lr3", "int", "int"), contract.row.parameters)
        assertEquals("h", contract.premium.name)
        assertEquals(listOf("dt5", "ea6", "wp3", "lr3", "int"), contract.premium.parameters)
        assertEquals("g0", contract.userGetter)
        assertEquals("aq8", contract.buttonOwner)
        assertEquals(listOf("wp3", "dt5", "boolean", "bp8", "zu0", "sp0", "i31", "uw5", "oq3", "lr3", "int", "int"), contract.button.parameters)
        assertEquals("qt3", contract.contentOwner)
        assertEquals("e", contract.contentField)
        assertEquals("w66", contract.uploadAction)
        assertEquals(9, contract.uploadVariant)
        assertEquals("byte", contract.variantType)
    }

    @Test fun unknownAndCrossedBuildsAreRejected() {
        assertNull(MyPageHostContract.forHost("6.208.0", 67458))
        assertNull(MyPageHostContract.forHost("6.192.1", 71335))
        assertNull(MyPageHostContract.forHost("6.208.1", 71335))
        assertNull(MyPageHostContract.forHost("unknown", 0))
    }

    @Test fun signaturesRequireEveryParameterAndStaticVoidReturn() {
        val call = MyPageHostContract.forHost("6.208.0", 71335)!!.row
        assertTrue(call.accepts("f", call.parameters, "void", true))
        assertFalse(call.accepts("f", call.parameters, "void", false))
        assertFalse(call.accepts("f", call.parameters, "java.lang.Object", true))
        assertFalse(call.accepts("h", call.parameters, "void", true))
        assertFalse(call.accepts("f", call.parameters.dropLast(1), "void", true))
        assertFalse(call.accepts("f", call.parameters.map { if (it == "lr3") "otherComposer" else it }, "void", true))
    }

    @Test fun reflectionMatcherRejectsInstanceAndReturningOverloads() {
        val call = MyPageHostContract.Call("render", listOf("java.lang.String", "int"))
        assertTrue(call.matches(Fixture::class.java.getDeclaredMethod("render", String::class.java, Int::class.javaPrimitiveType)))
        assertFalse(call.matches(Fixture::class.java.getDeclaredMethod("render", String::class.java)))
        assertFalse(call.matches(Fixture::class.java.getDeclaredMethod("render", Int::class.javaPrimitiveType)))
    }

    private class Fixture {
        fun render(text: String) { }
        companion object {
            @JvmStatic fun render(text: String, flags: Int) { }
            @JvmStatic fun render(flags: Int): Int = flags
        }
    }
}

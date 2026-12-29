package com.heihun.pixivplus.feature.slim

import org.junit.Assert.*
import org.junit.Test

class BottomHostContractTest {
    private val real = BottomHostContract.forHost("6.208.0", 71335)!!
    private val mapping = real.copy(activity = Owner::class.java.name, bindingClass = Binding::class.java.name)
    @Test fun exactVersionAndBindingDeclarations() {
        assertEquals("m", real.binding); assertEquals("o33", real.bindingClass); assertEquals("g", real.bottom)
        assertTrue(real.byteVariant); assertEquals(2, real.variant)
        val old = BottomHostContract.forHost("6.192.1", 67458)!!
        assertEquals("n", old.binding); assertEquals("f", old.bottom); assertEquals(6, old.variant)
        assertFalse(old.byteVariant)
    }
    @Test fun unknownAndCrossVersionsReject() {
        assertNull(BottomHostContract.forHost("6.208.0", 67458))
        assertNull(BottomHostContract.forHost("6.192.1", 71335))
        assertNull(BottomHostContract.forHost("6.208.1", 71335))
    }
    @Test fun exactBoundViewMatches() {
        val view = Any()
        assertTrue(mapping.matches(Owner(Binding(2, view)), view))
    }
    @Test fun replacedAndUnrelatedViewDoNotMatch() {
        val view = Any()
        assertFalse(mapping.matches(Owner(Binding(2, Any())), view))
        assertFalse(mapping.matches(Other(Binding(2, view)), view))
        assertFalse(mapping.matches(null, view))
    }
    @Test fun sharedBindingOtherVariantIsNotMainLayout() {
        val view = Any()
        assertFalse(mapping.matches(Owner(Binding(1, view)), view))
        assertFalse(mapping.matches(Owner(Any()), view))
    }
    @Test fun legacyIntVariantDoesNotAcceptByteTag() {
        val view = Any()
        val old = BottomHostContract.forHost("6.192.1", 67458)!!.copy(activity = OldOwner::class.java.name,
            bindingClass = OldBinding::class.java.name)
        assertTrue(old.matches(OldOwner(OldBinding(6, view)), view))
        assertFalse(mapping.copy(byteVariant = false).matches(Owner(Binding(2, view)), view))
    }
    private class Owner(val m: Any)
    private class Other(val m: Any)
    private class Binding(val a: Byte, val g: Any)
    private class OldOwner(val n: OldBinding)
    private class OldBinding(val a: Int, val f: Any)
}

package com.heihun.pixivplus.core.util

import org.junit.Assert.*
import org.junit.Test

class WorkPopupHostContractTest {
    private val old = WorkPopupHostContract.forHost("6.192.1", 67458)!!
    private val new = WorkPopupHostContract.forHost("6.208.0", 71335)!!
    private fun synthetic() = new.copy(subscriber = Owner::class.java.name, event = Event::class.java.name,
        listener = Callback::class.java.name, illust = Illust::class.java.name, novel = Novel::class.java.name)

    @Test fun `unknown or crossed hosts never receive a popup mapping`() {
        assertNull(WorkPopupHostContract.forHost("6.208.0", 67458))
        assertNull(WorkPopupHostContract.forHost("6.192.1", 71335))
        assertNull(WorkPopupHostContract.forHost("6.208.1", 71335))
    }

    @Test fun `event builder params dialog and callback are mapped independently`() {
        assertEquals(listOf("gx8", "hx8", "t67", "hk1", "nf", "jf", "of", "y"),
            listOf(old.subscriber, old.event, old.workBase, old.context, old.builder, old.params, old.dialog, old.listener))
        assertEquals(listOf("ij9", "jj9", "wo7", "dp1", "af", "we", "bf", "x"),
            listOf(new.subscriber, new.event, new.workBase, new.context, new.builder, new.params, new.dialog, new.listener))
        assertFalse(old.byteVariant)
        assertTrue(new.byteVariant)
        assertNull(new.resolve(javaClass.classLoader!!))
    }

    @Test fun `work recognition is exact and animation type is read only for illustrations`() {
        val contract = synthetic()
        assertTrue(contract.accepts(Illust("illust")))
        assertTrue(contract.accepts(Novel()))
        assertFalse(contract.accepts(Any()))
        assertFalse(contract.accepts(null))
        assertFalse(new.accepts(Illust("ugoira")))
        assertTrue(contract.isIllust(Illust("manga")))
        assertTrue(contract.isUgoira(Illust("ugoira")))
        assertFalse(contract.isUgoira(Illust("illust")))
        assertFalse(contract.isUgoira(Novel()))
    }

    @Test fun `new callback must capture the exact owner event and work by identity`() {
        val contract = synthetic()
        val owner = Owner()
        val work = Illust("illust")
        val event = Event(work)
        val callback = Callback(1.toByte(), event, owner, work)
        assertTrue(contract.matchesListener(callback, owner, event, work))
        assertFalse(contract.matchesListener(callback, Owner(), event, work))
        assertFalse(contract.matchesListener(callback, owner, Event(work), work))
        assertFalse(contract.matchesListener(callback, owner, event, Illust("illust")))
        assertFalse(contract.matchesListener(callback, owner, event, Novel()))
        event.a = Novel()
        assertFalse(contract.matchesListener(callback, owner, event, work))
    }

    @Test fun `listener variant never coerces int into byte or accepts other variants`() {
        val contract = synthetic()
        val owner = Owner()
        val work = Illust("illust")
        val event = Event(work)
        assertFalse(contract.matchesListener(Callback(1, event, owner, work), owner, event, work))
        assertFalse(contract.matchesListener(Callback(0.toByte(), event, owner, work), owner, event, work))
        assertFalse(contract.matchesListener(Callback(2.toByte(), event, owner, work), owner, event, work))
        assertFalse(contract.matchesListener(Any(), owner, event, work))
        assertTrue(contract.copy(byteVariant = false).matchesListener(Callback(1, event, owner, work), owner, event, work))
    }

    @Test fun `legacy illustration discriminator still uses its original field`() {
        val contract = old.copy(illust = OldIllust::class.java.name)
        assertTrue(contract.isIllust(OldIllust("illust")))
        assertTrue(contract.isUgoira(OldIllust("ugoira")))
        assertFalse(contract.isUgoira(OldIllust("manga")))
        assertFalse(contract.isUgoira(Illust("ugoira")))
    }

    private class Owner
    private class Event(var a: Any)
    private class Illust(val r: String)
    private class OldIllust(val type: String)
    private class Novel
    private class Callback(val a: Any, val b: Any, val c: Any, val d: Any)
}

package com.heihun.pixivplus.feature.pawchive

import org.junit.Assert.*
import org.junit.Test

class PawchiveHostContractTest {
    private val mapping = PawchiveHostContract.forHost("6.208.0", 71335)!!.copy(
        adapter = Adapter::class.java.name, userClass = User::class.java.name)
    @Test fun exactHostVersionPairsAreRequired() {
        assertNull(PawchiveHostContract.forHost("6.208.0", 67458))
        assertNull(PawchiveHostContract.forHost("6.192.1", 71335))
        assertNull(PawchiveHostContract.forHost("unknown", 71335))
        val old = PawchiveHostContract.forHost("6.192.1", 67458)!!
        assertEquals("s", old.target); assertNull(old.adapter); assertEquals("id", old.id)
        assertEquals("r", mapping.target); assertEquals("a", mapping.id)
    }
    @Test fun loadedAdapterUserMustMatchTheNativeProfileTarget() {
        val user = User(21)
        assertSame(user, mapping.currentUser(Page(21, Adapter(user))))
        assertNull(mapping.currentUser(Page(22, Adapter(user))))
        assertNull(mapping.currentUser(Page(0, Adapter(User(0)))))
        assertNull(mapping.currentUser(Page(21, null)))
        assertNull(mapping.currentUser(Page(21, Adapter(null))))
    }
    @Test fun shapeAloneDoesNotMakeAnObjectAUserOrAdapter() {
        assertNull(mapping.currentUser(Page(21, FakeAdapter(User(21)))))
        assertNull(mapping.copy(userClass = "unknown").currentUser(Page(21, Adapter(User(21)))))
        assertNull(mapping.userId(Any())); assertNull(mapping.userId(null))
    }
    @Test fun changedLoadedUserInvalidatesEarlierAuthorIdentity() {
        val adapter = Adapter(User(21))
        val page = Page(21, adapter)
        val original = mapping.currentUser(page)
        adapter.u = User(22)
        assertNull(mapping.currentUser(page))
        page.r = 22
        assertEquals(22L, mapping.userId(mapping.currentUser(page)))
        assertEquals(21L, mapping.userId(original))
    }
    @Test fun nameAndBiographyUseNewFieldsOnlyForVerifiedUserType() {
        val user = User(21)
        assertEquals("author", mapping.userName(user)); assertEquals("bio", mapping.userComment(user))
        assertNull(mapping.userName(Any())); assertNull(mapping.userComment(User(-1)))
    }
    @Test fun legacyStateFlowPathRemainsIndependentOfNewAdapter() {
        val old = mapping.copy(target = "s", adapter = null)
        val user = User(21)
        val page = LegacyPage(21, Model(Holder(Flow(State(user)))))
        assertSame(user, old.currentUser(page))
        page.s = 22
        assertNull(old.currentUser(page))
    }
    private class User(val a: Long, val b: String = "author", val d: String = "bio")
    private class Adapter(var u: User?)
    private class FakeAdapter(val u: User)
    private class Page(var r: Long, val o: Any?)
    private class LegacyPage(var s: Long, val model: Model) { fun m() = model }
    private class Model(val v: Holder)
    private class Holder(val a: Flow)
    private class Flow(val state: State) { fun getValue() = state }
    private class State(val a: User)
}

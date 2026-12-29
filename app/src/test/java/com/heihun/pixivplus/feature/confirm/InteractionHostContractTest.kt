package com.heihun.pixivplus.feature.confirm

import org.junit.Assert.*
import org.junit.Test

class InteractionHostContractTest {
    private val legacy = InteractionHostContract.forHost("6.192.1", 67458)!!
    private val current = InteractionHostContract.forHost("6.208.0", 71335)!!
    private fun synthetic() = current.copy(illustClass = Illust::class.java.name, novelClass = Novel::class.java.name,
        userClass = User::class.java.name, menuItems = mapOf(2 to MangaItem::class.java.name, 3 to NovelItem::class.java.name),
        menuModel = Series::class.java.name)

    @Test fun `unknown and crossed versions are rejected`() {
        assertNull(InteractionHostContract.forHost("6.208.0", 67458))
        assertNull(InteractionHostContract.forHost("6.192.1", 71335))
        assertNull(InteractionHostContract.forHost("6.209.0", 71335))
    }

    @Test fun `buttons wrapper watchlist and menu use separate exact contracts`() {
        assertEquals(listOf("q0", "sf0", "v13", "a34", "p26", "t67"),
            listOf(legacy.likeWrapper, legacy.watchButton, legacy.watchBinding, legacy.menuOpener, legacy.menuModel, legacy.workBase))
        assertEquals(listOf("i0", "ch0", "c83", "i84", "bj6", "wo7"),
            listOf(current.likeWrapper, current.watchButton, current.watchBinding, current.menuOpener, current.menuModel, current.workBase))
        assertEquals(mapOf(2 to "h26", 3 to "j26"), legacy.menuItems)
        assertEquals(mapOf(2 to "ti6", 3 to "vi6"), current.menuItems)
        assertEquals(listOf("long", "boolean", "long", "long", "xg", "long", "gg"), current.watchParameters)
        assertEquals("ph", legacy.watchParameters[4])
        assertEquals("tg", legacy.watchParameters[6])
    }

    @Test fun `synthetic variants require exact byte or int rather than numeric coercion`() {
        assertTrue(current.isVariant(13.toByte(), 13))
        assertTrue(legacy.isVariant(13, 13))
        assertFalse(current.isVariant(13, 13))
        assertFalse(legacy.isVariant(13.toByte(), 13))
        assertFalse(current.isVariant(12.toByte(), 13))
        assertFalse(current.isVariant(13L, 13))
        assertFalse(current.isVariant("13", 13))
        assertFalse(current.isVariant(null, 13))
    }

    @Test fun `bookmark targets read both work types without semantic getters`() {
        val contract = synthetic()
        assertEquals(InteractionTarget("illust", 10, InteractionAction.BOOKMARK_ADD), contract.bookmarkTarget(Illust(10, false)))
        assertEquals(InteractionTarget("novel", 20, InteractionAction.BOOKMARK_REMOVE), contract.bookmarkTarget(Novel(20, true)))
        assertNull(current.bookmarkTarget(Illust(10, false)))
        assertNull(contract.bookmarkTarget(User(10, false, null)))
        assertNull(contract.bookmarkTarget(Illust(0, false)))
        assertNull(contract.bookmarkTarget(Novel(-1, true)))
    }

    @Test fun `bookmark state change while dialog is open invalidates replay`() {
        val contract = synthetic()
        val work = Illust(10, false)
        val expected = contract.bookmarkTarget(work)!!
        work.g = true
        assertFalse(InteractionPolicy.canReplay(expected, contract.bookmarkTarget(work), true))
        assertFalse(InteractionPolicy.canReplay(expected, contract.bookmarkTarget(Illust(11, false)), true))
    }

    @Test fun `follow add remove and blocked user behavior are preserved`() {
        val contract = synthetic()
        assertEquals(InteractionTarget("user", 7, InteractionAction.FOLLOW_ADD), contract.followTarget(User(7, false, false)))
        assertEquals(InteractionTarget("user", 7, InteractionAction.FOLLOW_REMOVE), contract.followTarget(User(7, true, null)))
        assertNull(contract.followTarget(User(7, false, true)))
        assertNull(contract.followTarget(User(7, true, true)))
        assertNull(contract.followTarget(User(0, false, null)))
        assertNull(contract.followTarget(User(-1, true, null)))
        assertNull(current.followTarget(User(7, false, false)))
    }

    @Test fun `follow target must still match uid action and active session`() {
        val contract = synthetic()
        val user = User(7, false, null)
        val expected = contract.followTarget(user)!!
        assertTrue(InteractionPolicy.canReplay(expected, contract.followTarget(user), true))
        assertFalse(InteractionPolicy.canReplay(expected, contract.followTarget(user), false))
        user.f = true
        assertFalse(InteractionPolicy.canReplay(expected, contract.followTarget(user), true))
        assertFalse(InteractionPolicy.canReplay(expected, contract.followTarget(User(8, false, null)), true))
    }

    @Test fun `menu variants are paired to exact holder types`() {
        val contract = synthetic()
        val manga = MangaItem(Series(30))
        val novel = NovelItem(Series(40))
        assertTrue(contract.menuItemMatches(2.toByte(), manga))
        assertTrue(contract.menuItemMatches(3.toByte(), novel))
        assertFalse(contract.menuItemMatches(3.toByte(), manga))
        assertFalse(contract.menuItemMatches(2.toByte(), novel))
        assertFalse(contract.menuItemMatches(2, manga))
        assertFalse(contract.menuItemMatches(0.toByte(), manga))
        assertFalse(contract.menuItemMatches(2.toByte(), null))
    }

    @Test fun `menu deletion reads series id not list item id and rejects similar objects`() {
        val contract = synthetic()
        assertEquals(InteractionTarget(MangaItem::class.java.name, 30, InteractionAction.WATCHLIST_REMOVE),
            contract.menuTarget(MangaItem(Series(30))))
        assertEquals(InteractionTarget(NovelItem::class.java.name, 40, InteractionAction.WATCHLIST_REMOVE),
            contract.menuTarget(NovelItem(Series(40))))
        assertNull(contract.menuTarget(MangaItem(User(30, false, null))))
        assertNull(contract.menuTarget(MangaItem(Series(0))))
        assertNull(current.menuTarget(MangaItem(Series(30))))
    }

    @Test fun `legacy field names still read bookmark and follow states`() {
        val contract = legacy.copy(illustClass = OldWork::class.java.name, userClass = OldUser::class.java.name)
        assertEquals(InteractionTarget("illust", 10, InteractionAction.BOOKMARK_REMOVE), contract.bookmarkTarget(OldWork(10, true)))
        assertEquals(InteractionTarget("user", 7, InteractionAction.FOLLOW_ADD), contract.followTarget(OldUser(7, false, null)))
        assertNull(contract.followTarget(OldUser(7, false, true)))
    }

    private class Illust(val a: Long, var g: Boolean)
    private class Novel(val a: Long, val g: Boolean)
    private class User(val a: Long, var f: Boolean, val g: Boolean?)
    private class Series(val d: Long, val a: Long = 999)
    private class MangaItem(val b: Any)
    private class NovelItem(val b: Any)
    private class OldWork(val id: Long, val isBookmarked: Boolean)
    private class OldUser(val id: Long, val isFollowed: Boolean, val isAccessBlockingUser: Boolean?)
}

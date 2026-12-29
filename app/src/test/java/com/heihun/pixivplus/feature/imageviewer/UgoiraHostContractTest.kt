package com.heihun.pixivplus.feature.imageviewer

import org.junit.Assert.*
import org.junit.Test

class UgoiraHostContractTest {
    private val old = UgoiraHostContract.forHost("6.192.1", 67458)!!
    private val new = UgoiraHostContract.forHost("6.208.0", 71335)!!
    private val loader = javaClass.classLoader!!

    @Test fun `unknown and crossed versions reject animation contracts`() {
        assertNull(UgoiraHostContract.forHost("6.208.0", 67458))
        assertNull(UgoiraHostContract.forHost("6.192.1", 71335))
        assertNull(UgoiraHostContract.forHost("6.208.1", 71335))
    }

    @Test fun `download and renderer contracts remain version specific`() {
        assertEquals(listOf("sba", "wba", "kc2", "c"), listOf(old.downloadTask, old.renderer, old.model, old.modelEntity))
        assertEquals(listOf("j1b", "n1b", "oh2", "d"), listOf(new.downloadTask, new.renderer, new.model, new.modelEntity))
    }

    @Test fun `new preview callback has no synthetic variant field`() {
        assertEquals(listOf("nh2", "d", "b", "a"), listOf(new.previewCallback, new.previewMethod, new.previewHolder, new.previewModel))
        assertEquals(listOf("jc2", "e", "c", "b"), listOf(old.previewCallback, old.previewMethod, old.previewHolder, old.previewModel))
        assertTrue(new.byteState)
        assertFalse(old.byteState)
    }

    @Test fun `fullscreen page zoom and close variant are independently mapped`() {
        assertEquals(listOf("wf4", "ad5", "zh7", "x64"), listOf(new.pager, new.page, new.zoom, new.closeListener))
        assertEquals(3, new.closeVariant)
        assertEquals(listOf("r94", "s35", "q17", "r63"), listOf(old.pager, old.page, old.zoom, old.closeListener))
        assertEquals(25, old.closeVariant)
    }

    @Test fun `state reader does not coerce an incorrect boxed primitive`() {
        assertEquals(1, new.state(ByteRenderer(1)))
        assertEquals(4, old.state(IntRenderer(4)))
        assertNull(new.state(IntRenderer(1)))
        assertNull(old.state(ByteRenderer(1)))
        assertNull(new.state(Any()))
    }

    @Test fun `new state writes use byte for play hold and explicit pause`() {
        val renderer = ByteRenderer(1)
        for (state in listOf(2, 1, 4, 3)) {
            new.setState(renderer, state)
            assertEquals(state.toByte(), renderer.a)
        }
    }

    @Test fun `legacy state writes retain int field`() {
        val renderer = IntRenderer(1)
        for (state in listOf(2, 1, 4, 3)) {
            old.setState(renderer, state)
            assertEquals(state, renderer.a)
        }
    }

    @Test fun `wrong state type and invalid values are rejected before mutation`() {
        val renderer = IntRenderer(1)
        assertThrows(IllegalStateException::class.java) { new.setState(renderer, 4) }
        assertThrows(IllegalArgumentException::class.java) { old.setState(renderer, 128) }
        assertEquals(1, renderer.a)
    }

    @Test fun `new preview copies with all preservation bits and only replaces page metadata`() {
        val source = Work(42, User(), listOf("tag"), true, 600, 800, 9, Meta("original"), Any())
        val contract = synthetic()
        val result = contract.copyForPreview(source, "synthetic-cache-url", loader) as Work
        assertNotSame(source, result)
        assertEquals(42L, result.a)
        assertSame(source.user, result.user)
        assertSame(source.tags, result.tags)
        assertTrue(result.bookmarked)
        assertSame(source.extra, result.extra)
        assertEquals(600, result.s)
        assertEquals(800, result.t)
        assertEquals(1, result.l)
        assertEquals("synthetic-cache-url", result.u.url)
        assertEquals(9, source.l)
        assertEquals("original", source.u.url)
    }

    @Test fun `legacy copy still preserves user and bookmark state without a tags parameter`() {
        val source = OldWork(User(), true, 4, Meta("original"))
        val contract = old.copy(illust = OldWork::class.java.name, copyUser = User::class.java.name,
            meta = Meta::class.java.name)
        val result = contract.copyForPreview(source, "synthetic-old-url", loader) as OldWork
        assertNotSame(source, result)
        assertSame(source.user, result.user)
        assertTrue(result.bookmarked)
        assertEquals(1, result.pageCount)
        assertEquals("synthetic-old-url", result.metaSinglePage.url)
        assertEquals(4, source.pageCount)
        assertEquals("original", source.metaSinglePage.url)
    }

    @Test fun `wrong model or helper signature cannot alter source metadata`() {
        val source = Work(42, User(), emptyList(), false, 1, 1, 7, Meta("original"), null)
        assertThrows(IllegalStateException::class.java) { new.copyForPreview(source, "url", loader) }
        assertThrows(NoSuchElementException::class.java) {
            synthetic().copy(copyUser = String::class.java.name).copyForPreview(source, "url", loader)
        }
        assertEquals(7, source.l)
        assertEquals("original", source.u.url)
    }

    @Test fun `alias returned by invalid copy helper is rejected before replacing fields`() {
        val source = Work(-1, User(), emptyList(), false, 1, 1, 7, Meta("original"), null)
        assertThrows(IllegalStateException::class.java) { synthetic().copyForPreview(source, "url", loader) }
        assertEquals(7, source.l)
        assertEquals("original", source.u.url)
    }

    private fun synthetic() = new.copy(illust = Work::class.java.name, copyUser = User::class.java.name,
        meta = Meta::class.java.name)
    class ByteRenderer(var a: Byte)
    class IntRenderer(var a: Int)
    class User
    class Meta(val url: String)
    class Work(val a: Long, val user: User, val tags: List<String>, val bookmarked: Boolean,
        val s: Int, val t: Int, val l: Int, val u: Meta, val extra: Any?) {
        companion object {
            @JvmStatic fun f(source: Work, user: User?, tags: List<String>?, bookmarked: Boolean, mask: Int): Work {
                check(mask == 88)
                if (source.a < 0) return source
                return Work(source.a, if (mask and 8 != 0) source.user else user!!,
                    if (mask and 16 != 0) source.tags else tags!!,
                    if (mask and 64 != 0) source.bookmarked else bookmarked,
                    source.s, source.t, source.l, source.u, source.extra)
            }
        }
    }
    class OldWork(val user: User, val bookmarked: Boolean, val pageCount: Int, val metaSinglePage: Meta) {
        companion object {
            @JvmStatic fun a(source: OldWork, user: User?, bookmarked: Boolean, mask: Int): OldWork {
                check(mask == 72)
                return OldWork(if (mask and 8 != 0) source.user else user!!,
                    if (mask and 64 != 0) source.bookmarked else bookmarked, source.pageCount, source.metaSinglePage)
            }
        }
    }
}

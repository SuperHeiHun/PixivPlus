package com.heihun.pixivplus.core.util

import org.junit.Assert.*
import org.junit.Test

class WorkPopupSessionTest {
    @Test fun `appended actions preserve all host labels their identities and indices`() {
        val styled = StringBuilder("styled host title")
        val original = mutableListOf<CharSequence>(styled, "save", "mute", "hide")
        val actions = mutableListOf("module-mute", "module-save")
        val items = WorkPopupItems(original, actions) { it }
        assertEquals(listOf(styled, "save", "mute", "hide", "module-mute", "module-save"), items.labels.toList())
        assertSame(styled, items.labels[0])
        for (index in original.indices) {
            assertTrue(items.isHostIndex(index))
            assertNull(items.action(index))
        }
        assertEquals("module-mute", items.action(4))
        assertEquals("module-save", items.action(5))
        original.clear()
        actions.clear()
        assertTrue(items.isHostIndex(3))
        assertEquals("module-save", items.action(5))
    }

    @Test fun `negative cancellation and out of range indices never select actions`() {
        val items = WorkPopupItems(listOf<CharSequence>("host"), listOf("extra")) { it }
        for (index in listOf(Int.MIN_VALUE, -3, -2, -1, 2, 100, Int.MAX_VALUE)) {
            assertFalse(items.isHostIndex(index))
            assertNull(items.action(index))
        }
    }

    @Test fun `empty added list retains the original host index range`() {
        val items = WorkPopupItems(listOf<CharSequence>("share"), emptyList<String>()) { it }
        assertEquals(listOf("share"), items.labels.toList())
        assertTrue(items.isHostIndex(0))
        assertFalse(items.isHostIndex(1))
        assertNull(items.action(1))
    }

    @Test fun `scope is empty before and after the synchronous event`() {
        val scope = WorkPopupScope<Any>()
        val target = Any()
        assertNull(scope.current())
        val frame = scope.enter(target)
        assertSame(target, scope.current())
        scope.exit(frame)
        assertNull(scope.current())
    }

    @Test fun `nested valid event restores its outer target`() {
        val scope = WorkPopupScope<Any>()
        val outer = Any()
        val inner = Any()
        val first = scope.enter(outer)
        val second = scope.enter(inner)
        assertSame(inner, scope.current())
        scope.exit(second)
        assertSame(outer, scope.current())
        scope.exit(first)
        assertNull(scope.current())
    }

    @Test fun `nested invalid event masks the outer target until exit`() {
        val scope = WorkPopupScope<Any>()
        val target = Any()
        val first = scope.enter(target)
        val invalid = scope.enter(null)
        assertNull(scope.current())
        scope.exit(invalid)
        assertSame(target, scope.current())
        scope.exit(first)
        assertNull(scope.current())
    }

    @Test fun `scope cannot leak an event into asynchronous or unrelated threads`() {
        val scope = WorkPopupScope<Any>()
        val target = Any()
        val frame = scope.enter(target)
        val other = java.util.concurrent.atomic.AtomicReference<Any?>(target)
        Thread { other.set(scope.current()) }.apply { start(); join() }
        assertNull(other.get())
        assertSame(target, scope.current())
        scope.exit(frame)
    }

    @Test fun `unexpected unwind order clears rather than retaining a stale target`() {
        val scope = WorkPopupScope<Any>()
        val outer = scope.enter(Any())
        val inner = scope.enter(Any())
        scope.exit(outer)
        assertNull(scope.current())
        scope.exit(inner)
        assertNull(scope.current())
    }
}

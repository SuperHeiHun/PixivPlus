package com.heihun.pixivplus.feature.translate

import com.heihun.pixivplus.core.imagetranslate.MangaPage
import org.junit.Assert.*
import org.junit.Test

class MangaResultsTest {
    private fun page(text: String) = MangaPage(100, 100, emptyList(), text)

    @Test fun replacingCurrentPageKeepsOtherPagesAndAcceptsEmptyRefresh() {
        val results = MangaResults()
        results.record(0, "first", page("old"))
        results.record(1, "second", page("other"))
        val previous = results.get(0)
        val other = results.get(1)
        results.record(0, "first", page(""))
        assertNotSame(previous, results.get(0))
        assertTrue(results.get(0)!!.empty)
        assertSame(other, results.get(1))
    }

    @Test fun reusingDrawableOrViewDoesNotReuseAnotherPageBinding() {
        val image = Any()
        val drawable = Any()
        val first = PageBinding(image, drawable, 0)
        assertTrue(first.matches(image, drawable, 0))
        assertFalse(first.matches(image, drawable, 1))
        assertFalse(first.matches(Any(), drawable, 0))
        assertFalse(first.matches(image, Any(), 0))
        assertFalse(first.matches(image, null, 0))
    }

    @Test fun batchDistinguishesCompletedBlankFromPendingAndKeepsOriginalContextKey() {
        val results = MangaResults()
        results.record(2, "third-before-second", page(""))
        assertNull(results.get(1))
        results.record(1, "second", page(""))
        assertTrue(results.get(2)!!.empty)
        assertEquals("third-before-second", results.get(2)!!.key)
        assertNull(MangaResults().get(2))
    }

    @Test fun swipingBackPromotesRecentPageAndEvictsWithinBudget() {
        val results = MangaResults(10)
        val pages = List(3) { page("$it") }
        val keys = List(3) { MangaResults.Result("$it", false) }
        results.remember(keys[0], pages[0], 5)
        results.remember(keys[1], pages[1], 5)
        assertSame(pages[0], results.page(keys[0]))
        results.remember(keys[2], pages[2], 5)
        assertNull(results.page(keys[1]))
        assertSame(pages[0], results.page(keys[0]))
        assertSame(pages[2], results.page(keys[2]))
    }

    @Test fun lateReadCannotReplaceNewResultForSamePageAndKey() {
        val results = MangaResults()
        results.record(0, "key", page(""))
        val old = results.get(0)!!
        results.record(0, "key", page(""))
        results.remember(old, page("old"), 1)
        assertNotSame(old, results.get(0))
        assertNull(results.page(results.get(0)!!))
    }
}

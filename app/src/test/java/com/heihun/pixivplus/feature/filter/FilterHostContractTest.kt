package com.heihun.pixivplus.feature.filter

import com.heihun.pixivplus.core.net.FilterRules
import org.junit.Assert.*
import org.junit.Test

class FilterHostContractTest {
    private val legacy = FilterHostContract.forHost("6.192.1", 67458)!!
    private val current = FilterHostContract.forHost("6.208.0", 71335)!!

    @Test fun `unknown and crossed versions never select a contract`() {
        assertNull(FilterHostContract.forHost("6.208.0", 67458))
        assertNull(FilterHostContract.forHost("6.192.1", 71335))
        assertNull(FilterHostContract.forHost("6.209.0", 71335))
    }

    @Test fun `detail and caption contracts are isolated`() {
        assertEquals(listOf("a44", "xd0", "i", "L", "o", "setIllust"),
            listOf(legacy.fragment, legacy.detailBase, legacy.pagerField, legacy.illustField, legacy.toolbarField, legacy.captionMethod))
        assertEquals(listOf("u94", "if0", "h", "K", "t", "h"),
            listOf(current.fragment, current.detailBase, current.pagerField, current.illustField, current.toolbarField, current.captionMethod))
        assertEquals(1, legacy.captionParameters.size)
        assertEquals(listOf("bk7", "xg", "jp.pxv.android.feature.component.translation.TranslationDisplay"), current.captionParameters)
    }

    @Test fun `list rebuild and request attribution use separate method contracts`() {
        assertEquals(listOf("f83", "j", "bo6", "a", "bm1", "m", "lja", "s"),
            listOf(legacy.listAdapter, legacy.rebuild, legacy.retrofitCall, legacy.createCall,
                legacy.continuation, legacy.profileModel, legacy.profileModelClass, legacy.profileUid))
        assertEquals(listOf("ae3", "n", "o47", "b", "ie0", "n", "t9b", "r"),
            listOf(current.listAdapter, current.rebuild, current.retrofitCall, current.createCall,
                current.continuation, current.profileModel, current.profileModelClass, current.profileUid))
        assertEquals("c44", legacy.navigator)
        assertEquals("x94", current.navigator)
        assertEquals("td", legacy.navigatorParameters[3])
        assertEquals("md", current.navigatorParameters[3])
    }

    @Test fun `adapter recognition requires the named base not matching fields`() {
        val contract = current.copy(listAdapter = BaseAdapter::class.java.name)
        assertTrue(contract.isListAdapter(ChildAdapter::class.java))
        assertFalse(contract.isListAdapter(Work::class.java))
        assertFalse(current.isListAdapter(ChildAdapter::class.java))
        assertFalse(legacy.isListAdapter(ChildAdapter::class.java))
    }

    private fun synthetic() = current.copy(illustClass = Work::class.java.name,
        userClass = User::class.java.name, tagClass = Tag::class.java.name)

    @Test fun `new model reads author tags translated names caption and metrics without getters`() {
        val work = Work(42L, "title", User(7L, "author", "account"),
            listOf(Tag("original", "translated"), Tag("plain", null)), "caption", 123, 45)
        val result = FilterEntityReader.currentWork(work, synthetic())!!
        assertEquals(42L, result.id)
        assertEquals("title", result.title)
        assertEquals("caption", result.caption)
        assertNull(result.description)
        assertEquals(7L, result.authorId)
        assertEquals("author", result.authorName)
        assertEquals("account", result.authorAccount)
        assertEquals(listOf("original" to "translated", "plain" to null), result.tags)
        assertEquals(123L, result.totalViews)
        assertEquals(45L, result.totalBookmarks)
    }

    @Test fun `unrelated tag and user classes are not interpreted by shape`() {
        val result = FilterEntityReader.currentWork(Work(1, "", Tag("not-author", ""),
            listOf(User(8, "not-tag", ""), null), null, 0, 0), synthetic())!!
        assertNull(result.authorId)
        assertNull(result.authorName)
        assertTrue(result.tags.isEmpty())
        assertEquals(0L, result.totalViews)
    }

    @Test fun `wrong entity classes and nonpositive ids are rejected`() {
        val work = Work(1, "", null, null, null, 0, 0)
        assertNull(FilterEntityReader.currentWork(work, current))
        assertNull(FilterEntityReader.currentWork(Tag("", null), synthetic()))
        assertNull(FilterEntityReader.currentWork(Work(0, "", null, null, null, 0, 0), synthetic()))
        assertNull(FilterEntityReader.currentWork(Work(-1, "", null, null, null, 0, 0), synthetic()))
    }

    @Test fun `missing optional fields remain absent instead of inventing metrics`() {
        val contract = synthetic().copy(illustClass = MinimalWork::class.java.name)
        val result = FilterEntityReader.currentWork(MinimalWork(5), contract)!!
        assertNull(result.title)
        assertNull(result.caption)
        assertNull(result.totalViews)
        assertNull(result.totalBookmarks)
        assertTrue(result.tags.isEmpty())
    }

    @Test fun `new snapshot uses existing keyword translated tag and author semantics`() {
        val result = FilterEntityReader.currentWork(Work(1, "title", User(7, "author", "account"),
            listOf(Tag("original", "translated")), "caption", 100, 20), synthetic())!!
        assertTrue(result.matches(FilterRules(listOf("caption"), emptyList(), emptyList(), false)))
        assertTrue(result.matches(FilterRules(emptyList(), listOf("translated"), emptyList(), false)))
        val authors = FilterRules(emptyList(), emptyList(), listOf("7"), false)
        assertTrue(result.matches(authors))
        assertFalse(result.matches(authors, previewAuthor = 7))
        assertTrue(result.matches(authors, previewAuthor = 8))
        assertTrue(result.matches(FilterRules(listOf("caption"), emptyList(), listOf("7"), false), previewAuthor = 7))
    }

    private open class BaseAdapter
    private class ChildAdapter : BaseAdapter()
    private class User(val a: Long, val b: String, val c: String?)
    private class Tag(val a: String, val b: String?)
    private class Work(val a: Long, val b: String, val d: Any?, val e: List<*>?, val f: String?, val h: Int, val i: Int)
    private class MinimalWork(val a: Long)
}

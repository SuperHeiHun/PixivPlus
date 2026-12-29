package com.heihun.pixivplus.feature.novelsave

import org.junit.Assert.*
import org.junit.Test

class NovelSaveHostContractTest {
    private val current = NovelSaveHostContract.forHost("6.208.0", 71335)!!
    private val mapping = current.copy(novelClass = Novel::class.java.name, bindingClass = Binding::class.java.name)
    @Test fun exactVersionAndIndependentOldNewFields() {
        val old = NovelSaveHostContract.forHost("6.192.1", 67458)!!
        assertEquals(listOf("q", "p", "i13", "id"), listOf(old.target, old.binding, old.bindingClass, old.idField))
        assertEquals(listOf("p", "o", "q73", "a"), listOf(current.target, current.binding, current.bindingClass, current.idField))
        assertNull(NovelSaveHostContract.forHost("6.208.0", 67458))
        assertNull(NovelSaveHostContract.forHost("6.192.1", 71335))
        assertNull(NovelSaveHostContract.forHost("unknown", 71335))
        assertFalse(current.verify(javaClass.classLoader!!))
    }
    @Test fun targetAndLoadedNovelMustAgreeBeforeExport() {
        assertEquals(45L, mapping.novelId(Page(45, Novel(45))))
        assertNull(mapping.novelId(Page(45, Novel(46))))
        assertNull(mapping.novelId(Page(0, Novel(0))))
        assertNull(mapping.novelId(Page(-1, Novel(-1))))
        assertNull(mapping.novelId(Page(45, null)))
    }
    @Test fun foreignModelIsRejectedEvenWithAnIdField() {
        assertNull(current.novelId(Page(45, Novel(45))))
        assertNull(mapping.novelId(Page(45, Any())))
    }
    @Test fun exactBindingSuppliesContentAndDoesNotSearchOtherChildren() {
        val web = Any()
        assertSame(web, mapping.content(Page(45, Novel(45), Binding(web))))
        assertSame(web, mapping.toolbar(Page(45, Novel(45), Binding(web, web))))
        assertNull(mapping.content(Page(45, Novel(45), FakeBinding(web))))
        assertNull(mapping.content(Page(45, Novel(45), null)))
    }
    @Test fun switchingLoadedTargetFailsUntilBothSidesMatch() {
        val page = Page(45, Novel(45))
        page.p = 46
        assertNull(mapping.novelId(page))
        page.r = Novel(46)
        assertEquals(46L, mapping.novelId(page))
    }
    private class Novel(val a: Long)
    private class Binding(val v: Any, val k: Any? = null)
    private class FakeBinding(val v: Any)
    private class Page(var p: Long, var r: Any?, val o: Any? = null)
}

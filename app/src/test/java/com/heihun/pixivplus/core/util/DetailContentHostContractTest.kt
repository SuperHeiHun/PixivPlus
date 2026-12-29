package com.heihun.pixivplus.core.util

import org.junit.Assert.*
import org.junit.Test

class DetailContentHostContractTest {
    private val current = DetailContentHostContract.forHost("6.208.0", 71335)!!
    private val mapping = current.copy(profile = current.profile.copy(
        caption = current.profile.caption.copy(illustClass = Work::class.java.name),
        copyId = current.profile.copyId.copy(novelClass = Novel::class.java.name)))
    @Test fun exactCurrentVersion() { assertEquals("a", current.idField); assertEquals("if0", current.profile.detailBase) }
    @Test fun exactLegacyVersion() {
        val old = DetailContentHostContract.forHost("6.192.1", 67458)!!
        assertEquals("id", old.idField); assertEquals("f", old.profile.caption.entity)
        assertEquals("c", old.profile.caption.render)
    }
    @Test fun crossedVersionsRejected() {
        assertNull(DetailContentHostContract.forHost("6.208.0", 67458))
        assertNull(DetailContentHostContract.forHost("6.192.1", 71335))
    }
    @Test fun unknownVersionsRejected() { assertNull(DetailContentHostContract.forHost("6.208.1", 71335)) }
    @Test fun missingHostDeclarationsFailClosed() { assertFalse(current.verify(javaClass.classLoader!!)) }
    @Test fun exactModelIdRead() { assertEquals(41L, mapping.workId(Work(41))) }
    @Test fun novelModelAlsoAccepted() { assertEquals(42L, mapping.workId(Novel(42))) }
    @Test fun invalidIdsRejected() {
        assertNull(mapping.workId(Work(0))); assertNull(mapping.workId(Work(-1)))
    }
    @Test fun foreignModelWithSameFieldRejected() { assertNull(current.workId(Work(41))); assertNull(mapping.workId(null)) }
    @Test fun captionMustMatchExpectedWork() {
        val view = Caption(Work(41))
        assertTrue(mapping.matches(view, 41)); assertFalse(mapping.matches(view, 42))
        assertFalse(mapping.matches(view, null)); assertFalse(mapping.matches(view, 0))
    }
    @Test fun captionUsesExactBinding() {
        val text = Any()
        assertSame(text, mapping.captionText(Caption(Work(41), Binding(text))))
        assertNull(mapping.captionText(Caption(Work(41))))
    }
    @Test fun foreignCaptionEntityRejected() { assertNull(mapping.captionEntity(Caption(Any()))) }
    @Test fun asyncTargetRequiresIdentityAndId() {
        val work = Work(41)
        val target = DetailContentTarget(work, 41)
        assertTrue(target.matches(work, 41)); assertFalse(target.matches(Work(41), 41))
        assertFalse(target.matches(work, 42)); assertFalse(target.matches(null, 41))
    }
    @Test fun invalidAsyncTargetRejected() { val work = Work(0); assertFalse(DetailContentTarget(work, 0).matches(work, 0)) }
    private class Work(val a: Long)
    private class Novel(val a: Long)
    private class Binding(val f: Any)
    private class Caption(val l: Any, val k: Binding? = null)
}

package com.heihun.pixivplus.feature.translate

import org.junit.Assert.*
import org.junit.Test

class MangaSourceHostContractTest {
    private val current = MangaSourceHostContract.forHost("6.208.0", 71335)!!
    private val mapping = current.copy(illust = Work::class.java.name, singleClass = Single::class.java.name,
        pageClass = Page::class.java.name, urlsClass = Urls::class.java.name)
    private fun url(index: Int) = "https://i.pximg.net/img-original/synthetic_${index}.png"
    private fun work(count: Int = 2, type: String = "manga", id: Long = 12) =
        Work(id, count, type, Single(url(0)), (0 until count.coerceIn(0, 3)).map { Page(Urls(url(it))) })
    @Test fun exactHostVersionPairsAndLegacyMetadataClasses() {
        assertNull(MangaSourceHostContract.forHost("6.208.0", 67458))
        assertNull(MangaSourceHostContract.forHost("6.192.1", 71335))
        assertNull(MangaSourceHostContract.forHost("6.208.1", 71335))
        val old = MangaSourceHostContract.forHost("6.192.1", 67458)!!
        assertEquals("pageCount", old.count)
        assertEquals("jp.pxv.android.domain.commonentity.PixivMetaPage", old.pageClass)
        assertEquals("jp.pxv.android.domain.commonentity.dto.MetaPageImageUrlsApiModel", old.urlsClass)
        assertEquals("l", current.count); assertEquals("r", current.type)
    }
    @Test fun multiPageOrderAndNativeZeroBasedIndexArePreserved() {
        val result = mapping.read(work(), 1)!!
        assertEquals(12L, result.id); assertEquals(1, result.index)
        assertEquals(listOf(url(0), url(1)), result.urls); assertEquals(url(1), result.version)
    }
    @Test fun singlePageUsesOnlyVerifiedSingleOriginal() {
        assertEquals(listOf(url(0)), mapping.read(work(1, "illust"), 0)?.urls)
    }
    @Test fun animationUnknownTypeInvalidCountsIdsAndIndicesAreRejected() {
        assertNull(mapping.read(work(type = "ugoira"), 0))
        assertNull(mapping.read(work(type = "novel"), 0))
        assertNull(mapping.read(work(type = "unknown"), 0))
        assertNull(mapping.read(work(id = 0), 0)); assertNull(mapping.read(work(id = -1), 0))
        for (count in listOf(0, -1, 1001)) assertNull(mapping.read(work(count), 0))
        for (index in listOf(-1, 2, Int.MAX_VALUE)) assertNull(mapping.read(work(), index))
    }
    @Test fun incompletePageListsAndMissingOriginalsNeverGuessThumbnails() {
        assertNull(mapping.read(work().copy(v = emptyList()), 0))
        assertNull(mapping.read(work().copy(v = listOf(Page(Urls(url(0))), Page(Urls(null)))), 0))
        assertNull(mapping.read(work(1).copy(u = null), 0))
        assertNull(mapping.read(work(1).copy(u = Single(null)), 0))
    }
    @Test fun wrongNestedOrOuterTypesAreRejectedInsteadOfShapeMatched() {
        assertNull(current.read(work(), 0)); assertNull(mapping.read(Any(), 0))
        assertNull(mapping.read(work().copy(v = listOf(Any(), Any())), 0))
        assertNull(mapping.read(work().copy(v = listOf(Page(Any()), Page(Any()))), 0))
        assertNull(mapping.read(work(1).copy(u = Any()), 0))
    }
    @Test fun originalUrlsRetainPixivHttpsValidation() {
        for (url in listOf("http://i.pximg.net/x.png", "https://example.org/x.png",
            "https://user@i.pximg.net/x.png", "https://i.pximg.net:444/x.png")) {
            assertNull(mapping.read(work(1).copy(u = Single(url)), 0))
        }
    }
    @Test fun legacyFieldNamesCanReadTheSameValidatedMetadataWithoutNewFields() {
        val old = MangaSourceHostContract.forHost("6.192.1", 67458)!!.copy(
            illust = OldWork::class.java.name, singleClass = OldSingle::class.java.name,
            pageClass = OldPage::class.java.name, urlsClass = OldUrls::class.java.name)
        assertEquals(listOf(url(0)), old.read(OldWork(12, 1, "illust", OldSingle(url(0)), emptyList()), 0)?.urls)
        assertEquals(listOf(url(0), url(1)), old.read(OldWork(12, 2, "manga", null,
            listOf(OldPage(OldUrls(url(0))), OldPage(OldUrls(url(1))))), 1)?.urls)
    }
    private data class Work(val a: Long, val l: Int, val r: String, val u: Any?, val v: List<Any?>)
    private class Single(val a: String?)
    private class Page(val a: Any)
    private class Urls(val d: String?)
    private class OldWork(val id: Long, val pageCount: Int, val type: String,
        val metaSinglePage: Any?, val metaPages: List<Any?>)
    private class OldSingle(val originalImageUrl: String)
    private class OldPage(val imageUrls: OldUrls)
    private class OldUrls(val original: String)
}

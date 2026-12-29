package com.heihun.pixivplus.core.media

import org.junit.Assert.*
import org.junit.Test

class OriginalSourceHostContractTest {
    private val real = OriginalSourceHostContract.forHost("6.208.0", 71335)!!
    private val mapping = real.copy(illust = Work::class.java.name, singleClass = Single::class.java.name,
        pageClass = Page::class.java.name, urlsClass = Urls::class.java.name, imageClass = Top::class.java.name)
    private fun url(n: Int) = "https://i.pximg.net/img-original/synthetic_$n.png"
    private fun preview(n: Int) = "https://i.pximg.net/img-master/synthetic_$n.jpg"
    private fun work(count: Int = 1) = Work(23, count, "illust", Single(url(0)),
        (0 until count.coerceIn(0, 3)).map { Page(Urls(preview(it), null, url(it))) }, Top(preview(0), null))

    @Test fun exactPairsOnly() {
        assertNull(OriginalSourceHostContract.forHost("6.208.0", 67458))
        assertNull(OriginalSourceHostContract.forHost("6.192.1", 71335))
        assertNull(OriginalSourceHostContract.forHost("6.208.1", 71335))
        assertEquals("kg4", real.imageClass)
        assertEquals("d", real.original)
    }
    @Test fun singleOriginalAndTopPreview() {
        assertEquals(listOf(OriginalImage(1, url(0), preview(0))), mapping.read(work(), 23))
    }
    @Test fun multipageOrderAndOneBasedPageNumbers() {
        val result = mapping.read(work(3).copy(r = "manga"), 23)!!
        assertEquals(listOf(1, 2, 3), result.map { it.page })
        assertEquals((0..2).map(::url), result.map { it.url })
        assertEquals((0..2).map(::preview), result.map { it.previewUrl })
    }
    @Test fun expectedWorkIdIsRequired() {
        assertNull(mapping.read(work(), 24))
        assertNull(mapping.read(work().copy(a = 0), 0))
        assertNull(mapping.read(null, 23))
        assertFalse(mapping.matches(work(), -1))
    }
    @Test fun unknownOuterAndNestedClassesDoNotShapeMatch() {
        assertNull(real.read(work(), 23))
        assertNull(mapping.read(Any(), 23))
        assertNull(mapping.read(work().copy(u = Any(), v = emptyList()), 23))
        assertNull(mapping.read(work(2).copy(v = listOf(Page(Any()), Page(Any()))), 23))
    }
    @Test fun noOriginalNeverPromotesThumbnail() {
        assertNull(mapping.read(work().copy(u = null, v = emptyList()), 23))
        assertNull(mapping.read(work(2).copy(v = listOf(Page(Urls(preview(0), null, null)), Page(Urls(null, null, url(1))))), 23))
    }
    @Test fun singleCanUseFirstMetaPageOriginalAndPreview() {
        assertEquals(listOf(OriginalImage(1, url(0), preview(0))), mapping.read(work().copy(u = null, c = null), 23))
    }
    @Test fun invalidOriginalSchemesAndHostsRejectWholeLocalResult() {
        for (bad in listOf("http://i.pximg.net/x.png", "https://example.com/x.png",
                "https://u@i.pximg.net/x.png", "https://i.pximg.net:444/x.png")) {
            assertNull(mapping.read(work().copy(u = Single(bad)), 23))
        }
    }
    @Test fun invalidPreviewCanUseLargeButNeverChangesOriginal() {
        val result = mapping.read(work().copy(c = Top("https://example.com/x.png", preview(9))), 23)!!.single()
        assertEquals(url(0), result.url)
        assertEquals(preview(9), result.previewUrl)
    }
    @Test fun missingPreviewIsAllowed() {
        assertNull(mapping.read(work().copy(c = null, v = emptyList()), 23)!!.single().previewUrl)
    }
    @Test fun pageCountAndCompletenessAreBounded() {
        for (n in listOf(-1, 0, 1001)) assertNull(mapping.read(work(n), 23))
        assertNull(mapping.read(work(2).copy(v = emptyList()), 23))
        assertNull(mapping.read(work(2).copy(v = listOf(null, null)), 23))
    }
    @Test fun originalExportRetainsAnimationSupportButRejectsNovels() {
        assertNotNull(mapping.read(work().copy(r = "ugoira"), 23))
        assertNull(mapping.read(work().copy(r = "novel"), 23))
    }
    @Test fun legacySingleAndMultiPageFieldsRetainPreviews() {
        val old = OriginalSourceHostContract.forHost("6.192.1", 67458)!!.copy(
            illust = OldWork::class.java.name, singleClass = OldSingle::class.java.name,
            pageClass = OldPage::class.java.name, urlsClass = OldUrls::class.java.name,
            imageClass = OldTop::class.java.name)
        val single = OldWork(23, 1, "illust", OldSingle(url(0)), emptyList(), OldTop(preview(0), null))
        assertEquals(OriginalImage(1, url(0), preview(0)), old.read(single, 23)!!.single())
        val multi = OldWork(23, 2, "manga", null, (0..1).map { OldPage(OldUrls(preview(it), null, url(it))) }, null)
        assertEquals(listOf(OriginalImage(1, url(0), preview(0)), OriginalImage(2, url(1), preview(1))), old.read(multi, 23))
        assertEquals("jp.pxv.android.domain.commonentity.dto.ImageUrlsApiModel",
            OriginalSourceHostContract.forHost("6.192.1", 67458)!!.imageClass)
    }
    private data class Work(val a: Long, val l: Int, val r: String, val u: Any?, val v: List<Any?>, val c: Any?)
    private class Single(val a: String?)
    private class Page(val a: Any)
    private class Urls(val a: String?, val b: String?, val d: String?)
    private class Top(val a: String?, val b: String?)
    private class OldWork(val id: Long, val pageCount: Int, val type: String, val metaSinglePage: Any?, val metaPages: List<Any?>, val imageUrls: Any?)
    private class OldSingle(val originalImageUrl: String)
    private class OldPage(val imageUrls: OldUrls)
    private class OldUrls(val medium: String?, val large: String?, val original: String?)
    private class OldTop(val medium: String?, val large: String?)
}

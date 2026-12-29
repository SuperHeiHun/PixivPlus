import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.util.EntityReader
import org.junit.Assert.*
import org.junit.Test

/** Synthetic objects: no host bytecode or implementation is included. */
class EntityReaderVersionTest {
    private fun withHost(name: String, code: Long, block: () -> Unit) {
        val previousName = Host.versionName
        val previousCode = Host.versionCode
        try {
            Host.versionName = name
            Host.versionCode = code
            block()
        } finally {
            Host.versionName = previousName
            Host.versionCode = previousCode
        }
    }

    @Test fun currentModelReadsNestedMetadataAndStatistics() = withHost("6.208.0", 71335) {
        val work = bk7()
        assertEquals("synthetic title", EntityReader.title(work))
        assertEquals("MANGA", EntityReader.type(work, "ILLUST"))
        assertEquals("synthetic caption", EntityReader.caption(work))
        assertEquals(2, EntityReader.pageCount(work))
        assertEquals(120, EntityReader.width(work))
        assertEquals(240, EntityReader.height(work))
        assertEquals(11, EntityReader.totalView(work))
        assertEquals(7, EntityReader.totalBookmarks(work))
        assertEquals(3, EntityReader.totalComments(work))
        assertEquals(true, EntityReader.isBookmarked(work))
        assertEquals(42L, EntityReader.authorId(work))
        assertEquals("synthetic author", EntityReader.authorName(work))
        assertEquals("synthetic-account", EntityReader.authorAccount(work))
        assertEquals("avatar", EntityReader.authorInfo(work)?.avatarUrl)
        assertEquals(listOf("synthetic tag"), EntityReader.tags(work))
        assertEquals("medium", EntityReader.thumbnail(work))
        assertEquals("single-original", EntityReader.originalUrl(work))
        val page = EntityReader.pageImages(work).single()
        assertEquals("page-original", page.original)
        assertEquals("page-large", page.large)
        assertEquals("page-medium", page.medium)
    }

    @Test fun unknownBuildDoesNotReadObfuscatedFields() = withHost("6.208.0", 67458) {
        assertNull(EntityReader.authorInfo(bk7()))
        assertNull(EntityReader.caption(bk7()))
        assertEquals(0, EntityReader.pageCount(bk7()))
        assertTrue(EntityReader.pageImages(bk7()).isEmpty())
    }

    @Test fun currentMangaTypeOverridesStaleCachedIllustClassification() = withHost("6.208.0", 71335) {
        assertEquals("MANGA", EntityReader.type(bk7(), "ILLUST"))
        assertEquals("ILLUST", EntityReader.type(bk7().apply { r = "illust" }, "MANGA"))
    }

    @Test fun animationIsAnIllustrationHistoryEntryAndUnknownTypeUsesFallback() = withHost("6.208.0", 71335) {
        assertEquals("ILLUST", EntityReader.type(bk7().apply { r = "ugoira" }, "MANGA"))
        assertEquals("NOVEL", EntityReader.type(bk7().apply { r = "unknown" }, "NOVEL"))
        assertEquals("NOVEL", EntityReader.type(Any(), "NOVEL"))
    }

    @Test fun wrongHostCodeNeverUsesNewTypeFieldForHistory() = withHost("6.208.0", 67458) {
        assertEquals("ILLUST", EntityReader.type(bk7(), "ILLUST"))
    }

    @Test fun legacySemanticFieldsAndGettersRemainAvailable() = withHost("6.192.1", 67458) {
        val work = LegacyWork()
        assertEquals("legacy caption", EntityReader.caption(work))
        assertEquals(5, EntityReader.pageCount(work))
        assertEquals("legacy author", EntityReader.authorName(work))
        assertEquals(9, EntityReader.totalView(work))
        assertEquals("legacy-medium", EntityReader.thumbnail(work))
    }
}

private class bk7 {
    val b = "synthetic title"
    val c = kg4()
    val d = oo7()
    val e = listOf(ao7())
    val f = "synthetic caption"
    val g = true
    val h = 11
    val i = 7
    val j = 3
    val l = 2
    var r = "manga"
    val s = 120
    val t = 240
    val u = ul7()
    val v = listOf(rl7())
    fun getTitle() = b
}
private class oo7 {
    val a = 42L
    val b = "synthetic author"
    val c = "synthetic-account"
    val e = fn7()
}
private class fn7 { val a = "avatar" }
private class kg4 { val a = "medium"; val b = "large"; val c = "square" }
private class ao7 { val a = "synthetic tag" }
private class ul7 { val a = "single-original" }
private class rl7 { val a = tr5() }
private class tr5 { val a = "page-medium"; val b = "page-large"; val d = "page-original" }
private class LegacyWork {
    val caption = "legacy caption"
    val pageCount = 5
    fun getUser() = LegacyUser()
    fun getTotalView() = 9
    fun getImageUrls() = LegacyUrls()
}
private class LegacyUser { val name = "legacy author" }
private class LegacyUrls { fun getMedium() = "legacy-medium" }

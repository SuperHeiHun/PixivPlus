package com.heihun.pixivplus.core.net

import com.heihun.pixivplus.core.config.AuthorBlacklistRules
import com.heihun.pixivplus.core.db.AuthorProfileDao.Profile
import com.heihun.pixivplus.core.db.AuthorProfiles
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class AuthorPreviewTest {
    @Before fun reset() {
        PayloadProcessor.rules = FilterRules.EMPTY
        PayloadProcessor.historyEnabled = false
        PayloadProcessor.premiumEnabled = false
        PayloadProcessor.captionFixEnabled = false
        PayloadProcessor.detailSink = null
        PayloadProcessor.authorSink = null
        PayloadProcessor.resetCounters()
    }

    private fun work(uid: Long? = 123L, title: String = "normal", tag: String = "art") = JSONObject()
        .put("id", 900123L).put("title", title).put("caption", "caption")
        .put("user", JSONObject().put("id", uid ?: JSONObject.NULL).put("name", "blocked"))
        .put("tags", JSONArray().put(JSONObject().put("name", tag)))
    private fun rules() = FilterRules(listOf("keyword"), listOf("tag-rule"), listOf("123", "456", "blocked"), false)

    @Test fun bypassesOnlyExactAuthor() {
        assertTrue(rules().matches(work()))
        assertFalse(rules().matches(work(), 123L))
        assertTrue(rules().matches(work(456L), 123L))
        assertTrue(rules().matches(work(null), 123L))
    }
    @Test fun keywordStillFiltersPreview() { assertTrue(rules().matches(work(title = "keyword"), 123L)) }
    @Test fun captionStillFiltersPreview() { assertTrue(rules().matches(work().put("caption", "keyword"), 123L)) }
    @Test fun tagStillFiltersPreview() { assertTrue(rules().matches(work(tag = "tag-rule"), 123L)) }
    @Test fun translatedTagStillFiltersPreview() {
        val item = work().put("tags", JSONArray().put(JSONObject().put("translated_name", "tag-rule")))
        assertTrue(rules().matches(item, 123L))
    }
    @Test fun invalidPreviewDoesNotBypass() {
        assertTrue(rules().matches(work(), 0L))
        assertTrue(rules().matches(work(), -123L))
    }
    @Test fun wrappedModelsKeepKeywordAndAuthorRules() {
        assertFalse(rules().matches(JSONObject().put("app_model", work()), 123L))
        assertTrue(rules().matches(JSONObject().put("app_model", work(title = "keyword")), 123L))
        assertTrue(rules().matches(JSONObject().put("app_model", work(456L)), 123L))
    }
    @Test fun mixedThumbnailsAreNotBlanketExempt() {
        assertFalse(rules().matchesContent(JSONObject().put("thumbnails", JSONArray().put(work())), 123L))
        assertTrue(rules().matchesContent(JSONObject().put("thumbnails", JSONArray().put(work()).put(work(456L))), 123L))
        assertTrue(rules().matchesContent(JSONObject().put("thumbnails", JSONArray().put(work(tag = "tag-rule"))), 123L))
    }
    @Test fun processorScopesPreviewToInvocation() {
        PayloadProcessor.rules = rules()
        val input = JSONObject().put("illusts", JSONArray().put(work()).put(work(456L)).put(work(title = "keyword"))).toString()
        val preview = JSONObject(PayloadProcessor.process(input, 123L)!!).getJSONArray("illusts")
        assertEquals(1, preview.length())
        assertEquals(123L, preview.getJSONObject(0).getJSONObject("user").getLong("id"))
        assertEquals(0, JSONObject(PayloadProcessor.process(input)!!).getJSONArray("illusts").length())
    }
    @Test fun novelListUsesSameScopedRules() {
        PayloadProcessor.rules = rules()
        val input = JSONObject().put("novels", JSONArray().put(work()).put(work(456L))).toString()
        assertEquals(1, JSONObject(PayloadProcessor.process(input, 123L)!!).getJSONArray("novels").length())
    }
    @Test fun collectsBlockedAuthorBeforeRemovingWorkWithoutHistory() {
        val uid = 812341L
        PayloadProcessor.rules = FilterRules(emptyList(), emptyList(), listOf(uid.toString()), false)
        val before = PayloadProcessor.workIndexSize()
        val item = work(uid).put("id", 91812341L)
        item.getJSONObject("user").put("profile_image_urls", JSONObject().put("medium", "https://i.pximg.net/avatar.jpg"))
        assertNotNull(PayloadProcessor.process(JSONObject().put("illusts", JSONArray().put(item)).toString()))
        assertEquals("blocked", AuthorProfiles.query(listOf(uid))[uid]?.name)
        assertEquals("https://i.pximg.net/avatar.jpg", AuthorProfiles.query(listOf(uid))[uid]?.avatarUrl)
        assertEquals(before, PayloadProcessor.workIndexSize())
        assertNull(PayloadProcessor.lookupWork(91812341L))
    }
    @Test fun collectsUserDetailInNoWorkMarkerBranch() {
        val uid = 812342L
        PayloadProcessor.rules = FilterRules(emptyList(), emptyList(), listOf(uid.toString()), false)
        val input = JSONObject().put("user", JSONObject().put("id", uid).put("name", "profile-only"))
        assertNull(PayloadProcessor.process(input.toString()))
        assertEquals("profile-only", AuthorProfiles.query(listOf(uid))[uid]?.name)
        assertEquals(0L, PayloadProcessor.processedCount())
    }
    @Test fun acceptsOnlyAuthorWorkEndpoints() {
        assertEquals(123L, AuthorPreviewPolicy.requestAuthor("GET", "https://app-api.pixiv.net/v1/user/illusts?filter=for_android&user_id=123&type=illust"))
        assertEquals(123L, AuthorPreviewPolicy.requestAuthor("GET", "https://app-api.pixiv.net:443/v1/user/novels?user_id=123&offset=30"))
    }
    @Test fun rejectsOtherEndpointsAndAuthorities() {
        listOf("http://app-api.pixiv.net/v1/user/illusts?user_id=123",
            "https://evil.example/v1/user/illusts?user_id=123",
            "https://app-api.pixiv.net:444/v1/user/illusts?user_id=123",
            "https://name@app-api.pixiv.net/v1/user/illusts?user_id=123",
            "https://app-api.pixiv.net/v1/user/bookmarks/illust?user_id=123",
            "https://app-api.pixiv.net/v1/search/illust?user_id=123",
            "https://app-api.pixiv.net/v1/illust/recommended?user_id=123",
            "https://app-api.pixiv.net/v1/user/illusts/?user_id=123",
            "https://app-api.pixiv.net/v1/user/illusts?user_id=123#fragment").forEach {
            assertNull(it, AuthorPreviewPolicy.requestAuthor("GET", it))
        }
        assertNull(AuthorPreviewPolicy.requestAuthor("POST", "https://app-api.pixiv.net/v1/user/illusts?user_id=123"))
    }
    @Test fun requiresUniquePositiveUid() {
        listOf("", "user_id", "user_id=0", "user_id=-1", "user_id=+123", "user_id=1.2", "user_id=9223372036854775808",
            "user_id=123&user_id=123", "user_id=123&user%5Fid=123", "user_id=%ZZ").forEach {
            assertNull(it, AuthorPreviewPolicy.requestAuthor("GET", "https://app-api.pixiv.net/v1/user/illusts?$it"))
        }
    }
    @Test fun sessionMustRemainActiveAndSameAuthor() {
        assertTrue(AuthorPreviewPolicy.canUse(1, 1, 123, 123, true))
        assertFalse(AuthorPreviewPolicy.canUse(1, 1, 123, 123, false))
        assertFalse(AuthorPreviewPolicy.canUse(1, 2, 123, 123, true))
        assertFalse(AuthorPreviewPolicy.canUse(1, null, 123, null, true))
        assertFalse(AuthorPreviewPolicy.canUse(1, 1, 123, 456, true))
        assertFalse(AuthorPreviewPolicy.canUse(0, 0, 123, 123, true))
    }
    private class Node(val links: MutableList<Any> = mutableListOf())
    @Test fun originRequiresOwnerIdentityNotForegroundOrEqualValue() {
        val owner = Node()
        val origin = Node(mutableListOf(Node(), Node(mutableListOf(owner))))
        assertTrue(AuthorPreviewOrigin.belongs(origin, { it === owner }, { (it as? Node)?.links.orEmpty() }))
        assertFalse(AuthorPreviewOrigin.belongs(Node(), { it === owner }, { (it as? Node)?.links.orEmpty() }))
    }
    @Test fun cyclicOrExcessiveOriginsFailClosed() {
        val cycle = Node().apply { links.add(this) }
        val owner = Node()
        assertFalse(AuthorPreviewOrigin.belongs(cycle, { it === owner }, { (it as Node).links }))
        var deep = owner
        repeat(18) { deep = Node(mutableListOf(deep)) }
        assertFalse(AuthorPreviewOrigin.belongs(deep, { it === owner }, { (it as Node).links }))
    }
    @Test fun legacyRulesDoNotGuessIdentity() {
        val entries = AuthorBlacklistRules.entries("123\nblocked\n\"name,with;punctuation\"")
        assertEquals(123L, entries[0].authorId)
        assertNull(entries[1].authorId)
        assertNull(entries[2].authorId)
        assertNull(AuthorBlacklistRules.id("0"))
        assertNull(AuthorBlacklistRules.id("1.2"))
    }
    @Test fun removalPreservesOtherQuotedAndLegacyRules() {
        val raw = "123\n1234\n\"name,with;punctuation\"\nblocked"
        assertEquals(listOf("1234", "name,with;punctuation", "blocked"), FilterRules.parse(AuthorBlacklistRules.remove(raw, "123")))
        assertEquals(listOf("123", "1234", "blocked"), FilterRules.parse(AuthorBlacklistRules.remove(raw, "name,with;punctuation")))
    }
    @Test fun profileMergeKeepsMissingFieldsAndAcceptsRename() {
        val old = Profile(123, "old", "account", "avatar")
        assertEquals(Profile(123, "new", "account", "avatar"), Profile(123, "new", " ", null).merge(old))
        assertEquals(old, Profile(123, null, null, null).merge(old))
        assertEquals(Profile(456, null, null, null), Profile(456, null, null, null).merge(old))
    }

    @Test fun allWorksRequiresSameAuthorFromActiveAuthorizedRoot() {
        for (type in listOf("ILLUST", "MANGA", "ILLUST_MANGA", "NOVEL")) {
            assertTrue(AuthorPreviewPolicy.canEnterWorks(1, 1, 123, 123, AuthorPreviewPolicy.WORKS_ACTIVITY, type, true))
        }
        assertFalse(AuthorPreviewPolicy.canEnterWorks(1, 1, 123, 456, AuthorPreviewPolicy.WORKS_ACTIVITY, "ILLUST", true))
        assertFalse(AuthorPreviewPolicy.canEnterWorks(1, 1, 123, 123, AuthorPreviewPolicy.WORKS_ACTIVITY, "ILLUST", false))
    }
    @Test fun ordinaryOrExpiredAllWorksNavigationDoesNotInherit() {
        assertFalse(AuthorPreviewPolicy.canEnterWorks(1, null, 123, 123, AuthorPreviewPolicy.WORKS_ACTIVITY, "ILLUST", true))
        assertFalse(AuthorPreviewPolicy.canEnterWorks(1, 2, 123, 123, AuthorPreviewPolicy.WORKS_ACTIVITY, "ILLUST", true))
        assertFalse(AuthorPreviewPolicy.canEnterWorks(0, 0, 123, 123, AuthorPreviewPolicy.WORKS_ACTIVITY, "ILLUST", true))
    }
    @Test fun otherPagesAndWorkTypesDoNotInherit() {
        for (page in listOf("jp.pxv.android.MainActivity", "jp.pxv.android.feature.userprofile.activity.UserProfileActivity",
            "jp.pxv.android.feature.userwork.activity.UserWorkWithoutProfileActivity", "BookmarkActivity")) {
            assertFalse(AuthorPreviewPolicy.canEnterWorks(1, 1, 123, 123, page, "ILLUST", true))
        }
        for (type in listOf(null, "BOOKMARK", "SEARCH", "illust")) {
            assertFalse(AuthorPreviewPolicy.canEnterWorks(1, 1, 123, 123, AuthorPreviewPolicy.WORKS_ACTIVITY, type, true))
        }
    }
    @Test fun sameAuthorRequestsCannotCrossPageInstances() {
        val root = Any()
        val works = Any()
        assertTrue(AuthorPreviewPolicy.canUsePage(1, 1, 123, 123, works, works, true))
        assertFalse(AuthorPreviewPolicy.canUsePage(1, 1, 123, 123, root, works, true))
        assertFalse(AuthorPreviewPolicy.canUsePage(1, 1, 123, 123, works, Any(), true))
    }
    @Test fun worksPauseDestroyAndRootExitRejectOldResponses() {
        val works = Any()
        assertFalse(AuthorPreviewPolicy.canUsePage(1, 1, 123, 123, works, works, false))
        assertFalse(AuthorPreviewPolicy.canUsePage(1, 1, 123, 123, works, null, true))
        assertFalse(AuthorPreviewPolicy.canUsePage(1, null, 123, null, works, works, true))
        assertFalse(AuthorPreviewPolicy.canUsePage(1, 2, 123, 123, works, works, true))
        assertTrue(AuthorPreviewPolicy.canUsePage(1, 1, 123, 123, works, works, true))
    }
}

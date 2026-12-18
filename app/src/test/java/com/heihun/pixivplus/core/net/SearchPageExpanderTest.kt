package com.heihun.pixivplus.core.net

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchPageExpanderTest {
    private val initialUrl = "https://app-api.pixiv.net/v1/search/illust?word=sample&sort=date_asc"

    private fun work(id: Long, views: Int) = JSONObject().put("id", id).put("total_view", views)
    private fun page(vararg works: JSONObject, next: String?) = JSONObject()
        .put("illusts", JSONArray().apply { works.forEach { put(it) } })
        .put("next_url", next ?: JSONObject.NULL)
        .toString()

    @Test fun `fills each response to thirty eligible works across multiple pages`() {
        val continuation = "$initialUrl&cursor=2"
        val afterFetch = "$initialUrl&cursor=3"
        val initial = page(work(1, 1), next = continuation)
        var requested: String? = null
        val rules = FilterRules(emptyList(), emptyList(), emptyList(), false, minimumViews = 100)
        val expanded = SearchPageExpander.expand(initial, initialUrl, rules, null) {
            requested = it
            page(*Array(30) { index -> work(index + 2L, 500) }, next = afterFetch)
        }
        val root = JSONObject(expanded)
        assertEquals(continuation, requested)
        assertEquals(31, root.getJSONArray("illusts").length())
        assertEquals(afterFetch, root.getString("next_url"))
        val works = root.getJSONArray("illusts")
        assertTrue(rules.matches(works.getJSONObject(0), isSearchResponse = true))
        assertFalse(rules.matches(works.getJSONObject(1), isSearchResponse = true))
        assertEquals(30, (0 until works.length()).count {
            !rules.matches(works.getJSONObject(it), isSearchResponse = true)
        })
    }

    @Test fun `continues beyond two pages until thirty qualifying works are gathered`() {
        var calls = 0
        val initial = page(work(1, 1), next = "$initialUrl&cursor=2")
        val expanded = SearchPageExpander.expand(initial, initialUrl,
            FilterRules(emptyList(), emptyList(), emptyList(), false, minimumViews = 100), null) { url ->
            calls++
            val cursor = url.substringAfter("cursor=").toInt()
            val pageWorks = Array(10) { index -> work((cursor - 1L) * 10L + index, 100) }
            page(*pageWorks, next = if (cursor == 4) null else "$initialUrl&cursor=${cursor + 1}")
        }
        val root = JSONObject(expanded)
        assertEquals(3, calls)
        assertEquals(31, root.getJSONArray("illusts").length())
        assertTrue(root.isNull("next_url"))
    }

    @Test fun `returns available results when the server has no further page`() {
        val exhausted = page(work(1, 1), next = "$initialUrl&cursor=2")
        val rules = FilterRules(emptyList(), emptyList(), emptyList(), false, minimumViews = 100)
        val expanded = SearchPageExpander.expand(exhausted, initialUrl, rules, null) {
            page(work(2, 2), next = null)
        }
        val root = JSONObject(expanded)
        assertEquals(2, root.getJSONArray("illusts").length())
        assertTrue(root.isNull("next_url"))
    }

    @Test fun `fills to thirty for keyword filters without metric thresholds`() {
        val rules = FilterRules(listOf("keep"), emptyList(), emptyList(), false)
        val initial = JSONObject()
            .put("illusts", JSONArray().put(JSONObject().put("id", 1).put("title", "discard")))
            .put("next_url", "$initialUrl&cursor=2")
            .toString()
        var calls = 0
        val expanded = SearchPageExpander.expand(initial, initialUrl, rules, null) {
            calls++
            page(*Array(30) { index -> JSONObject().put("id", index + 2).put("title", "keep this") }, next = null)
        }
        assertEquals(1, calls)
        assertEquals(31, JSONObject(expanded).getJSONArray("illusts").length())
    }

    @Test fun `unsafe continuation and no thresholds do not make requests`() {
        val unsafe = page(work(1, 1), next = "https://example.com/v1/search/illust?cursor=2")
        var calls = 0
        val rules = FilterRules(emptyList(), emptyList(), emptyList(), false, minimumViews = 100)
        assertEquals(unsafe, SearchPageExpander.expand(unsafe, initialUrl, rules, null) { calls++; null })
        assertEquals(0, calls)

        val noRules = FilterRules(emptyList(), emptyList(), emptyList(), false)
        val normal = page(work(1, 1), next = "$initialUrl&cursor=2")
        assertEquals(normal, SearchPageExpander.expand(normal, initialUrl, noRules, null) { calls++; null })
        assertEquals(0, calls)
    }

    @Test fun `repeated continuation URL stops instead of looping`() {
        val repeated = "$initialUrl&cursor=2"
        val initial = page(work(1, 1), next = repeated)
        var calls = 0
        val expanded = SearchPageExpander.expand(initial, initialUrl,
            FilterRules(emptyList(), emptyList(), emptyList(), false, minimumViews = 100), null) {
            calls++
            page(work(2, 100), next = repeated)
        }
        assertEquals(1, calls)
        assertEquals(2, JSONObject(expanded).getJSONArray("illusts").length())
    }

    @Test fun `pagination is restricted to same HTTPS search path`() {
        assertTrue(SearchRequestPolicy.isSafeContinuation(initialUrl, "$initialUrl&cursor=2"))
        assertFalse(SearchRequestPolicy.isSafeContinuation(initialUrl,
            "http://app-api.pixiv.net/v1/search/illust?cursor=2"))
        assertFalse(SearchRequestPolicy.isSafeContinuation(initialUrl,
            "https://attacker.example/v1/search/illust?cursor=2"))
        assertFalse(SearchRequestPolicy.isSafeContinuation(initialUrl,
            "https://app-api.pixiv.net/v1/illust/recommended?cursor=2"))
    }

    @Test fun `search result activity context is exact`() {
        assertTrue(SearchRequestPolicy.isSearchResultsActivity(
            "jp.pxv.android.feature.search.searchresult.SearchResultActivity"))
        assertFalse(SearchRequestPolicy.isSearchResultsActivity("jp.pxv.android.feature.home.HomeActivity"))
    }

    @Test fun `recognizes only supported search endpoints and chronological sorts`() {
        assertTrue(SearchRequestPolicy.isSearchUrl(initialUrl))
        assertTrue(SearchRequestPolicy.isSearchUrl("https://app-api.pixiv.net/v1/search/popular-preview/illust?word=x"))
        assertFalse(SearchRequestPolicy.isSearchUrl("https://app-api.pixiv.net/v1/search/other?word=x"))
        assertFalse(SearchRequestPolicy.isSearchUrl("https://attacker.example/v1/search/illust?word=x"))
        assertTrue(SearchRequestPolicy.isChronological(initialUrl))
        assertTrue(SearchRequestPolicy.isChronological(initialUrl.replace("date_asc", "date_desc")))
        assertFalse(SearchRequestPolicy.isChronological(initialUrl.replace("date_asc", "popular_desc")))
    }
}

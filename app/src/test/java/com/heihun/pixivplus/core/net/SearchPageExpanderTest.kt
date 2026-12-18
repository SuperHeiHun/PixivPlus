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

    @Test fun `fills a thinned chronological page from the server continuation`() {
        val continuation = "$initialUrl&cursor=2"
        val afterFetch = "$initialUrl&cursor=3"
        val initial = page(work(1, 1), next = continuation)
        var requested: String? = null
        val rules = FilterRules(emptyList(), emptyList(), emptyList(), false, minimumViews = 100)
        val expanded = SearchPageExpander.expand(initial, initialUrl, rules, null) {
            requested = it
            page(work(2, 500), next = afterFetch)
        }
        val root = JSONObject(expanded)
        assertEquals(continuation, requested)
        assertEquals(2, root.getJSONArray("illusts").length())
        assertEquals(afterFetch, root.getString("next_url"))
        val works = root.getJSONArray("illusts")
        assertTrue(rules.matches(works.getJSONObject(0), isSearchResponse = true))
        assertFalse(rules.matches(works.getJSONObject(1), isSearchResponse = true))
    }

    @Test fun `supplement page requests have a strict cap`() {
        var calls = 0
        val initial = page(work(1, 1), next = "$initialUrl&cursor=2")
        val expanded = SearchPageExpander.expand(initial, initialUrl,
            FilterRules(emptyList(), emptyList(), emptyList(), false, minimumViews = 100), null) { url ->
            calls++
            val cursor = url.substringAfter("cursor=").toInt()
            page(work(cursor.toLong(), 1), next = "$initialUrl&cursor=${cursor + 1}")
        }
        assertEquals(SearchPageExpander.MAX_ADDITIONAL_PAGES, calls)
        assertEquals(3, JSONObject(expanded).getJSONArray("illusts").length())
    }

    @Test fun `unsafe continuation and missing metrics fail open without a request`() {
        val unsafe = page(work(1, 1), next = "https://example.com/v1/search/illust?cursor=2")
        var calls = 0
        val rules = FilterRules(emptyList(), emptyList(), emptyList(), false, minimumViews = 100)
        assertEquals(unsafe, SearchPageExpander.expand(unsafe, initialUrl, rules, null) { calls++; null })
        assertEquals(0, calls)

        val missing = page(JSONObject().put("id", 2), next = "$initialUrl&cursor=2")
        assertEquals(missing, SearchPageExpander.expand(missing, initialUrl, rules, null) { calls++; null })
        assertEquals(0, calls)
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

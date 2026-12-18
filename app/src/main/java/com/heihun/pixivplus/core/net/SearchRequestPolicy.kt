package com.heihun.pixivplus.core.net

import java.net.URI

/** Identifies Pixiv search requests without logging or persisting the search query. */
internal object SearchRequestPolicy {
    private val searchPaths = setOf(
        "/v1/search/illust",
        "/v1/search/novel",
        "/v1/search/popular-preview/illust",
        "/v1/search/popular-preview/novel"
    )

    fun isSearchUrl(url: String): Boolean = runCatching {
        val uri = URI(url)
        uri.scheme.equals("https", true) && uri.host.equals("app-api.pixiv.net", true) && uri.path in searchPaths
    }.getOrDefault(false)

    fun isSafeContinuation(originalUrl: String, nextUrl: String): Boolean =
        isSearchUrl(originalUrl) && isSearchUrl(nextUrl) && runCatching {
            val original = URI(originalUrl)
            val next = URI(nextUrl)
            original.host.equals(next.host, true) && original.path == next.path
        }.getOrDefault(false)

    fun isChronological(url: String): Boolean = runCatching {
        val sort = URI(url).rawQuery.orEmpty().split('&')
            .firstOrNull { it.substringBefore('=') == "sort" }
            ?.substringAfter('=', "")
        sort == "date_desc" || sort == "date_asc"
    }.getOrDefault(false)

    fun isSearchResultsActivity(className: String): Boolean =
        className == "jp.pxv.android.feature.search.searchresult.SearchResultActivity"
}

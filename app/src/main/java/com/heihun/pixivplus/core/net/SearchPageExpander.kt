package com.heihun.pixivplus.core.net

import org.json.JSONArray
import org.json.JSONObject

/** Serial continuation fetches until the response target is met or the server has no next page. */
internal object SearchPageExpander {
    const val TARGET_WORKS_PER_RESPONSE = 30

    fun expand(
        initialJson: String,
        initialUrl: String,
        rules: FilterRules,
        previewAuthorId: Long?,
        fetchPage: (String) -> String?
    ): String {
        if (!SearchRequestPolicy.isSearchUrl(initialUrl) || !rules.hasRules) return initialJson
        return runCatching {
            val root = JSONObject(initialJson)
            val listKey = listKey(root) ?: return initialJson
            val items = root.optJSONArray(listKey) ?: return initialJson
            if (countVisible(items, listKey, rules, previewAuthorId) >= TARGET_WORKS_PER_RESPONSE) return initialJson

            var nextUrl = root.optString("next_url").takeUnless { it.isBlank() || it == "null" }
                ?: return initialJson
            val visited = HashSet<String>().apply { add(initialUrl) }
            var fetchedPage = false
            while (countVisible(items, listKey, rules, previewAuthorId) < TARGET_WORKS_PER_RESPONSE) {
                if (!SearchRequestPolicy.isSafeContinuation(initialUrl, nextUrl)) break
                if (!visited.add(nextUrl)) break
                val pageText = fetchPage(nextUrl) ?: break
                val page = runCatching { JSONObject(pageText) }.getOrNull() ?: break
                val pageItems = page.optJSONArray(listKey) ?: break
                appendUnique(items, pageItems, listKey)
                fetchedPage = true
                nextUrl = page.optString("next_url").takeUnless { it.isBlank() || it == "null" }.orEmpty()
                root.put("next_url", nextUrl.ifEmpty { JSONObject.NULL })
                if (nextUrl.isEmpty()) break
            }
            if (!fetchedPage) initialJson else root.toString()
        }.getOrDefault(initialJson)
    }

    private fun listKey(root: JSONObject): String? = when {
        root.optJSONArray("illusts") != null -> "illusts"
        root.optJSONArray("novels") != null -> "novels"
        root.optJSONArray("contents") != null -> "contents"
        else -> null
    }

    private fun countVisible(items: JSONArray, key: String, rules: FilterRules, previewAuthorId: Long?): Int {
        var count = 0
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            if (key == "contents") {
                if (item.optJSONArray("thumbnails") != null &&
                    !rules.matchesContent(item, previewAuthorId, isSearchResponse = true)) count++
            } else if (!rules.matches(item, previewAuthorId, isSearchResponse = true)) {
                count++
            }
        }
        return count
    }

    private fun appendUnique(target: JSONArray, incoming: JSONArray, key: String) {
        val known = HashSet<String>()
        for (index in 0 until target.length()) target.optJSONObject(index)?.let { identity(it, key)?.let(known::add) }
        for (index in 0 until incoming.length()) {
            val item = incoming.optJSONObject(index) ?: continue
            val id = identity(item, key)
            if (id == null || known.add(id)) target.put(item)
        }
    }

    private fun identity(item: JSONObject, key: String): String? {
        if (key != "contents") return item.optLong("id", 0L).takeIf { it > 0L }?.toString()
        val ids = item.optJSONArray("thumbnails") ?: return null
        return (0 until ids.length()).mapNotNull { index ->
            ids.optJSONObject(index)?.optLong("id", 0L)?.takeIf { it > 0L }?.toString()
        }.takeIf { it.isNotEmpty() }?.joinToString(",")
    }
}

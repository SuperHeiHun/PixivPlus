package com.heihun.pixivplus.core.net

import org.json.JSONObject
import java.net.URI

/** Strictly matches the author-detail request and merges only same-UID web profile fields. */
internal object AuthorProfilePayload {
    fun authorId(method: String, url: String): Long? {
        return try {
            val uri = URI(url)
            if (!method.equals("GET", ignoreCase = true) || !uri.scheme.equals("https", true) ||
                !uri.host.equals("app-api.pixiv.net", true) || uri.port != -1 ||
                uri.rawPath != "/v1/user/detail") return null
            val id = uri.rawQuery.orEmpty().split('&').asSequence()
                .mapNotNull { part ->
                    val pair = part.split('=', limit = 2)
                    if (pair.firstOrNull() == "user_id") pair.getOrNull(1)?.toLongOrNull() else null
                }.firstOrNull() ?: return null
            id.takeIf { it in 1..999_999_999_999L }
        } catch (_: Exception) { null }
    }

    fun merge(appText: String, webText: String, expectedId: Long): String? {
        return try {
            if (appText.length > MAX_BODY_CHARS || webText.length > MAX_BODY_CHARS || expectedId <= 0) return null
            val app = JSONObject(appText)
            val web = JSONObject(webText)
            if (app.optBoolean("error") || web.optBoolean("error")) return null
            val appUser = app.optJSONObject("user") ?: return null
            val appProfile = app.optJSONObject("profile") ?: return null
            val body = web.optJSONObject("body") ?: return null
            val webUser = body.optJSONObject("user") ?: return null
            val webProfile = body.optJSONObject("profile") ?: return null
            if (appUser.optLong("id") != expectedId || webUser.optLong("id") != expectedId) return null

            val comment = webUser.optString("comment").takeIf(String::isNotBlank)
                ?: appUser.optString("comment").takeIf(String::isNotBlank)
            for (key in PROFILE_LINK_FIELDS) {
                val value = webProfile.optString(key).takeIf(String::isNotBlank) ?: continue
                appProfile.put(key, value)
            }
            // Keep the public social-link map even when the Android model ignores unknown fields;
            // current and future profile renderers can consume the same validated source data.
            val social = webProfile.optJSONObject("social")
            social?.let { appProfile.put("social", JSONObject(it.toString())) }
            val restoredComment = appendSocialLinks(comment, webProfile, social)
            if (restoredComment != null) appUser.put("comment", restoredComment)
            app.toString()
        } catch (_: Exception) { null }
    }

    private const val MAX_BODY_CHARS = 2 * 1024 * 1024
    private val PROFILE_LINK_FIELDS = listOf("webpage", "twitter_account", "twitter_url")

    private fun appendSocialLinks(comment: String?, profile: JSONObject, social: JSONObject?): String? {
        val text = comment.orEmpty().trim()
        val links = LinkedHashSet<String>()
        for (key in listOf("webpage", "twitter_url")) profile.optString(key).let(::safeWebUrl)?.let(links::add)
        social?.keys()?.forEach { key ->
            val item = social.opt(key)
            val url = when (item) {
                is String -> item
                is JSONObject -> item.optString("url").ifBlank { item.optString("link") }
                else -> ""
            }
            safeWebUrl(url)?.let(links::add)
        }
        val missing = links.filterNot { text.contains(it, ignoreCase = true) }
        if (text.isEmpty() && missing.isEmpty()) return null
        return if (missing.isEmpty()) text else (listOf(text).filter(String::isNotEmpty) + missing).joinToString("\n")
    }

    private fun safeWebUrl(value: String): String? = try {
        val uri = URI(value.trim().let { if (it.startsWith("www.", true)) "https://$it" else it })
        if (!uri.scheme.equals("https", true) && !uri.scheme.equals("http", true)) null
        else if (uri.host.isNullOrBlank() || uri.userInfo != null) null
        else uri.toASCIIString()
    } catch (_: Exception) { null }
}

package com.heihun.pixivplus.core.net

import org.json.JSONObject
import java.net.URI

internal data class AuthorProfileLink(val label: String, val url: String)
internal data class AuthorProfileContent(
    val bio: String,
    val links: List<AuthorProfileLink>,
    val bioHtml: String = ""
)

/** Extracts a same-UID native bio value and standalone links, never links from the biography. */
internal object AuthorProfilePayload {
    fun parseWebProfile(webText: String, expectedId: Long): AuthorProfileContent? {
        return try {
            if (webText.length > MAX_BODY_CHARS || expectedId <= 0) return null
            val root = JSONObject(webText)
            if (root.optBoolean("error")) return null
            val body = root.optJSONObject("body") ?: return null
            // Pixiv's real ajax/user/{id} payload places userId/comment/webpage/social
            // directly under body, unlike the app-api UserResponse model.
            val responseId = body.optLong("userId", body.optLong("id", 0L))
            if (responseId != expectedId) return null

            val links = LinkedHashMap<String, AuthorProfileLink>()
            fun add(label: String, raw: String, emailAllowed: Boolean = false) {
                val url = safeUrl(raw, emailAllowed) ?: return
                links.putIfAbsent(url, AuthorProfileLink(label, url))
            }
            add("homepage", body.optString("webpage"))
            add("x", body.optString("twitter_url"))
            body.optJSONObject("social")?.let { social ->
                val keys = social.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val item = social.opt(key)
                    val raw = when (item) {
                        is String -> item
                        is JSONObject -> item.optString("url").ifBlank { item.optString("link") }
                        else -> ""
                    }
                    add(labelFor(key), raw, key.contains("mail", ignoreCase = true))
                }
            }
            // Return comment/commentHtml for the host's native Compose biography link enhancer.
            // Never add links from either field to the standalone icon row.
            AuthorProfileContent(
                body.optString("comment").take(MAX_BIO_CHARS),
                links.values.take(MAX_LINKS),
                body.optString("commentHtml").take(MAX_BIO_CHARS * 2)
            )
        } catch (_: Exception) { null }
    }

    private fun safeUrl(raw: String, emailAllowed: Boolean): String? {
        val value = raw.trim().takeIf { it.isNotEmpty() && it.length <= MAX_URL_CHARS } ?: return null
        if (emailAllowed) {
            val address = value.removePrefix("mailto:").takeIf { value.startsWith("mailto:", true) } ?: value
            if (address.matches(EMAIL) && !address.contains("..")) return "mailto:$address"
        }
        val normalized = when {
            value.startsWith("//") -> "https:$value"
            value.startsWith("www.", true) -> "https://$value"
            !value.contains("://") -> "https://$value"
            else -> value
        }
        val uri = try { URI(normalized) } catch (_: Exception) { return null }
        if (uri.scheme.equals("mailto", true) || uri.scheme.equals("javascript", true) || uri.scheme.equals("file", true)) return null
        if (!uri.scheme.equals("https", true) && !uri.scheme.equals("http", true)) return null
        if (uri.host.isNullOrBlank() || uri.userInfo != null || (uri.port != -1 && uri.port !in 1..65535)) return null
        return uri.toASCIIString()
    }

    private fun labelFor(value: String): String = when (value.lowercase()) {
        "twitter", "x" -> "x"
        "fanbox" -> "fanbox"
        "homepage", "webpage", "website" -> "homepage"
        "email", "mail" -> "email"
        "pawoo", "tumblr", "booth", "skeb", "instagram", "youtube", "bluesky", "bsky", "twitch", "pixiv" ->
            value.replaceFirstChar { it.uppercase() }
        else -> value.take(24).ifBlank { "link" }
    }

    private const val MAX_BODY_CHARS = 2 * 1024 * 1024
    private const val MAX_BIO_CHARS = 16 * 1024
    private const val MAX_URL_CHARS = 4096
    private const val MAX_LINKS = 16
    private val EMAIL = Regex("[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+")
}

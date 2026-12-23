package com.heihun.pixivplus.feature.pawchive

import com.heihun.pixivplus.core.translate.CaptionLinks
import java.net.URI
import java.net.URLEncoder
import java.util.Locale

internal object PawchiveSearchPolicy {
    enum class Service(val query: String, val label: String) {
        FANBOX("fanbox", "FANBOX"), PATREON("patreon", "Patreon")
    }
    fun usernameQuery(name: String?, service: Service): String? =
        name?.takeIf { service == Service.FANBOX && it.isNotBlank() }
    fun isCurrentIllust(expected: Long, current: Long?, visibleForeground: Boolean) =
        expected > 0 && expected == current && visibleForeground
    private val creatorName = Regex("[a-zA-Z0-9][a-zA-Z0-9-]{0,62}")

    fun registrationName(value: String, service: Service = Service.FANBOX): String? {
        val link = CaptionLinks.fromUrl(value, 0, value.length.coerceAtLeast(1)) ?: return null
        val uri = try { URI(link.webUrl) } catch (_: Exception) { return null }
        if (uri.userInfo != null || uri.port !in listOf(-1, 80, 443)) return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (service == Service.PATREON) {
            if (host !in setOf("patreon.com", "www.patreon.com")) return null
            val path = uri.path.orEmpty()
            // Public legacy and /c/ creator pages currently redirect to canonical /cw/{slug}.
            val name = Regex("^/(?:c/|cw/)?([a-zA-Z0-9_][a-zA-Z0-9_-]{0,99})(?:/.*)?$")
                .matchEntire(path)?.groupValues?.get(1) ?: return null
            val reserved = setOf("c", "cw", "user", "posts", "join", "login", "logout", "signup", "search", "explore",
                "home", "settings", "checkout", "messages", "notifications", "creation", "creators", "about",
                "policy", "legal", "privacy", "terms", "oauth2", "api", "product", "apps", "pricing", "features")
            return name.takeIf { it.lowercase(Locale.ROOT) !in reserved && it.any(Char::isLetter) }
        }
        val name = if (host in setOf("fanbox.cc", "www.fanbox.cc"))
            Regex("^/@([a-zA-Z0-9-]+)(?:/.*)?$").matchEntire(uri.path.orEmpty())?.groupValues?.get(1)
        else if (host.endsWith(".fanbox.cc")) host.removeSuffix(".fanbox.cc").takeIf {
            '.' !in it && it !in setOf("www", "api", "downloads", "payment")
        } else null
        return name?.takeIf { creatorName.matches(it) }?.lowercase(Locale.ROOT)
    }

    fun registrationNames(comment: String, service: Service = Service.FANBOX): List<String> {
        if (comment.length > 128 * 1024) return emptyList()
        return CaptionLinks.find(comment.replace("&amp;", "&")).asSequence()
            .mapNotNull { registrationName(it.webUrl, service) }
            .distinctBy { it.lowercase(Locale.ROOT) }.take(20).toList()
    }

    fun registrationNamesFromSources(sources: List<String>, service: Service = Service.FANBOX): List<String> =
        sources.asSequence().flatMap { registrationNames(it, service).asSequence() }
            .distinctBy { it.lowercase(Locale.ROOT) }.take(20).toList()

    fun searchUrl(query: String, service: Service = Service.FANBOX): String? {
        val trimmed = query.trim().takeIf { it.isNotEmpty() && it.length <= 200 } ?: return null
        return "https://pawchive.pw/artists?service=${service.query}&q=" + URLEncoder.encode(trimmed, "UTF-8")
    }
}

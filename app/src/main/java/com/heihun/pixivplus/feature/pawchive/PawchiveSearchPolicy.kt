package com.heihun.pixivplus.feature.pawchive

import com.heihun.pixivplus.core.translate.CaptionLinks
import java.net.URI
import java.net.URLEncoder
import java.util.Locale

internal object PawchiveSearchPolicy {
    fun isCurrentIllust(expected: Long, current: Long?, visibleForeground: Boolean) =
        expected > 0 && expected == current && visibleForeground
    private val creatorName = Regex("[a-zA-Z0-9][a-zA-Z0-9-]{0,62}")
    private val urlPattern = Regex("https?://[^\\s<>\"']+", RegexOption.IGNORE_CASE)

    fun registrationName(value: String): String? {
        val link = CaptionLinks.fromUrl(value, 0, value.length.coerceAtLeast(1)) ?: return null
        val uri = try { URI(link.webUrl) } catch (_: Exception) { return null }
        if (uri.userInfo != null || uri.port !in listOf(-1, 80, 443)) return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        val name = if (host in setOf("fanbox.cc", "www.fanbox.cc"))
            Regex("^/@([a-zA-Z0-9-]+)(?:/.*)?$").matchEntire(uri.path.orEmpty())?.groupValues?.get(1)
        else if (host.endsWith(".fanbox.cc")) host.removeSuffix(".fanbox.cc").takeIf {
            '.' !in it && it !in setOf("www", "api", "downloads", "payment")
        } else null
        return name?.takeIf { creatorName.matches(it) }?.lowercase(Locale.ROOT)
    }

    fun registrationNames(comment: String): List<String> {
        if (comment.length > 128 * 1024) return emptyList()
        return urlPattern.findAll(comment.replace("&amp;", "&"))
            .mapNotNull { registrationName(it.value.trimEnd('.', ',', '。', '、', ')', '）')) }
            .distinct().take(20).toList()
    }

    fun registrationNamesFromSources(sources: List<String>): List<String> =
        sources.asSequence().flatMap { registrationNames(it).asSequence() }.distinct().take(20).toList()

    fun searchUrl(query: String): String? {
        val trimmed = query.trim().takeIf { it.isNotEmpty() && it.length <= 200 } ?: return null
        return "https://pawchive.pw/artists?service=fanbox&q=" + URLEncoder.encode(trimmed, "UTF-8")
    }
}

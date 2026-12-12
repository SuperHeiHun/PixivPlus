package com.heihun.pixivplus.core.translate

import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/** 只解包真实 Pixiv jump 地址，不请求跳转服务、不解码最终网址的查询参数。 */
object LinkNavigationPolicy {
    fun originalUrl(value: String): String? {
        var url = value.trim()
        if (url.length > 16 * 1024) return null
        repeat(5) {
            val uri = try { URI(url) } catch (_: Exception) { return null }
            if (uri.scheme?.lowercase(Locale.ROOT) !in setOf("http", "https") ||
                uri.host.isNullOrBlank() ||
                (uri.port != -1 && uri.port !in 1..65535)) return null
            val jump = uri.userInfo == null && uri.host.lowercase(Locale.ROOT) in setOf("pixiv.net", "www.pixiv.net") &&
                uri.port in listOf(-1, 80, 443) && uri.path == "/jump.php"
            if (!jump) return url
            val query = uri.rawQuery?.takeIf { it.isNotEmpty() } ?: return null
            val target = (if (query.startsWith("url=")) query.removePrefix("url=") else query) +
                (uri.rawFragment?.let { "#$it" } ?: "")
            url = if (target.startsWith("https://", true) || target.startsWith("http://", true)) target
                else try { URLDecoder.decode(target, "UTF-8") } catch (_: Exception) { return null }
        }
        return null // 嵌套过深或无法解包的 jump 不发往浏览器。
    }

    fun isInternal(link: CaptionLinks.Link) = link.deepLink.startsWith("pixiv://")
    fun needsConfirmation(enabled: Boolean, link: CaptionLinks.Link) = enabled && !isInternal(link)
}

package com.heihun.pixivplus.core.net

import java.net.URI
import java.net.URLDecoder

/** 仅作者自己的作品列表可申请放行；收藏、推荐、搜索和任意其他域名均不匹配。 */
internal object AuthorPreviewPolicy {
    const val WORKS_ACTIVITY = "jp.pxv.android.feature.userwork.activity.UserWorkActivity"
    fun canEnterWorks(session: Long, currentSession: Long?, author: Long, targetAuthor: Long,
        targetClass: String?, workType: String?, sourceIsActiveRoot: Boolean): Boolean =
        session > 0 && session == currentSession && author > 0 && author == targetAuthor &&
            sourceIsActiveRoot && targetClass == WORKS_ACTIVITY &&
            workType in setOf("ILLUST", "MANGA", "ILLUST_MANGA", "NOVEL")

    fun requestAuthor(method: String, url: String): Long? {
        if (method != "GET") return null
        return try {
            val uri = URI(url)
            if (uri.scheme != "https" || uri.host != "app-api.pixiv.net" || uri.userInfo != null ||
                uri.port !in listOf(-1, 443) || uri.fragment != null ||
                uri.rawPath !in setOf("/v1/user/illusts", "/v1/user/novels")) return null
            val ids = uri.rawQuery.orEmpty().split('&').mapNotNull {
                val parts = it.split('=', limit = 2)
                if (URLDecoder.decode(parts[0], "UTF-8") != "user_id") null
                else if (parts.size == 2) URLDecoder.decode(parts[1], "UTF-8") else ""
            }
            ids.singleOrNull()?.takeIf { it.isNotEmpty() && it.all { ch -> ch in '0'..'9' } }
                ?.toLongOrNull()?.takeIf { it > 0 }
        } catch (_: Exception) { null }
    }

    fun canUse(session: Long, currentSession: Long?, author: Long, currentAuthor: Long?, pageActive: Boolean) =
        session > 0 && session == currentSession && author > 0 && author == currentAuthor && pageActive

    fun canUsePage(session: Long, currentSession: Long?, author: Long, currentAuthor: Long?,
        capturedPage: Any, currentPage: Any?, pageActive: Boolean) =
        capturedPage === currentPage && canUse(session, currentSession, author, currentAuthor, pageActive)
}

package com.heihun.pixivplus.core.net

import android.webkit.CookieManager
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.Runtime
import com.heihun.pixivplus.core.util.ForegroundActivityTracker
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/** Restores the public author comment and social URLs that the Android API omits. */
internal object AuthorProfileFix {
    private const val TAG = "AuthorProfileFix"
    private const val URL_TEMPLATE = "https://www.pixiv.net/ajax/user/%d?lang=zh"
    private const val PROFILE_ACTIVITY = "jp.pxv.android.feature.userprofile.activity.UserProfileActivity"
    private const val TTL_MS = 10 * 60 * 1000L
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    private val cache = ConcurrentHashMap<Long, Entry>()
    private val inflight = java.util.Collections.newSetFromMap(ConcurrentHashMap<Long, Boolean>())
    private data class Entry(val time: Long, val text: String)

    fun restore(appPayload: String, authorId: Long): String {
        if (authorId <= 0) return appPayload
        val activity = ForegroundActivityTracker.resumedActivity() ?: return appPayload
        if (activity.javaClass.name != PROFILE_ACTIVITY || activity.intent?.getLongExtra("USER_ID", -1L) != authorId)
            return appPayload
        val now = System.currentTimeMillis()
        val cached = cache[authorId]?.takeIf { now - it.time in 0..TTL_MS }
        val web = cached?.text ?: fetch(authorId)?.also {
            if (cache.size > 500) cache.clear()
            cache[authorId] = Entry(now, it)
        }
        if (web == null) return appPayload
        return AuthorProfilePayload.merge(appPayload, web, authorId) ?: appPayload
    }

    private fun fetch(authorId: Long): String? {
        if (!inflight.add(authorId)) return null
        return try {
            val store = Runtime.configOrNull() ?: return null
            val headers = linkedMapOf(
                "Accept" to "application/json, text/plain, */*",
                "Accept-Language" to "zh-CN,zh;q=0.9,en;q=0.7",
                "Referer" to "https://www.pixiv.net/",
                "User-Agent" to USER_AGENT
            )
            val cookie = try { CookieManager.getInstance().getCookie("https://www.pixiv.net") }
                catch (_: Throwable) { null }
            cookie?.takeIf(String::isNotBlank)?.let { headers["Cookie"] = it }
            val response = ProxyHttp.get(store, URL(String.format(java.util.Locale.ROOT, URL_TEMPLATE, authorId)), headers,
                maxBodyChars = 2 * 1024 * 1024, connectTimeoutMs = 4000, readTimeoutMs = 6000) ?: return null
            if (response.code != 200) {
                ModuleLog.d(TAG, "profile fallback HTTP ${response.code} for UID $authorId")
                return null
            }
            response.body
        } catch (t: Throwable) {
            ModuleLog.w(TAG, "profile fallback failed for UID $authorId (${t.javaClass.simpleName})")
            null
        } finally {
            inflight.remove(authorId)
        }
    }
}

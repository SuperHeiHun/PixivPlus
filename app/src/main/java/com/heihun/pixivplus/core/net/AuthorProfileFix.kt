package com.heihun.pixivplus.core.net

import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import com.heihun.pixivplus.core.Runtime
import com.heihun.pixivplus.core.log.ModuleLog
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Page-scoped asynchronous fetch of the public author profile used by the profile header overlay. */
internal object AuthorProfileFix {
    private const val TAG = "AuthorProfileFix"
    private const val PROFILE_URL = "https://www.pixiv.net/ajax/user/%d?full=1&lang=zh"
    private const val TTL_MS = 10 * 60 * 1000L
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    private val cache = ConcurrentHashMap<Long, CacheEntry>()
    private val callbacks = HashMap<Long, MutableList<(AuthorProfileContent?) -> Unit>>()
    private val lock = Any()
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "plp-author-profile-links").apply { isDaemon = true } }

    private data class CacheEntry(val time: Long, val content: AuthorProfileContent)

    fun load(authorId: Long, callback: (AuthorProfileContent?) -> Unit) {
        if (authorId <= 0) { callback(null); return }
        cache[authorId]?.takeIf { System.currentTimeMillis() - it.time in 0..TTL_MS }?.let {
            main.post { callback(it.content) }
            return
        }
        val start = synchronized(lock) {
            val waiting = callbacks[authorId]
            if (waiting != null) {
                waiting.add(callback)
                false
            } else {
                callbacks[authorId] = mutableListOf(callback)
                true
            }
        }
        if (!start) return
        worker.execute {
            val content = fetch(authorId)
            if (content != null) {
                if (cache.size > 500) cache.clear()
                cache[authorId] = CacheEntry(System.currentTimeMillis(), content)
            }
            val waiting = synchronized(lock) { callbacks.remove(authorId).orEmpty() }
            main.post { waiting.forEach { it(content) } }
        }
    }

    private fun fetch(authorId: Long): AuthorProfileContent? {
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
            val response = ProxyHttp.get(store, URL(String.format(java.util.Locale.ROOT, PROFILE_URL, authorId)), headers,
                maxBodyChars = 2 * 1024 * 1024, connectTimeoutMs = 4000, readTimeoutMs = 6000) ?: return null
            if (response.code != 200) {
                ModuleLog.d(TAG, "profile request returned HTTP ${response.code}")
                return null
            }
            AuthorProfilePayload.parseWebProfile(response.body, authorId)
        } catch (t: Throwable) {
            ModuleLog.w(TAG, "public profile request failed (${t.javaClass.simpleName})")
            null
        }
    }
}

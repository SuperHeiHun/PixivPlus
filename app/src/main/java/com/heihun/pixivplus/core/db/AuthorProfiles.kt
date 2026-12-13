package com.heihun.pixivplus.core.db

import com.heihun.pixivplus.core.Runtime
import java.util.concurrent.Executors

/** 独立于浏览历史开关；只缓存作者资料，不保存被过滤作品。 */
internal object AuthorProfiles {
    private val cache = LinkedHashMap<Long, AuthorProfileDao.Profile>()
    private val dirty = LinkedHashMap<Long, AuthorProfileDao.Profile>()
    private var draining = false
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "plp-author-profile").apply { isDaemon = true } }

    @Synchronized fun remember(profile: AuthorProfileDao.Profile) {
        if (profile.authorId <= 0) return
        val old = cache[profile.authorId]
        val value = profile.merge(old)
        if (value == old) return
        if (cache.size >= 1000 && !cache.containsKey(profile.authorId)) cache.remove(cache.keys.first())
        cache[profile.authorId] = value
        if (dirty.size >= 1000 && !dirty.containsKey(profile.authorId)) dirty.remove(dirty.keys.first())
        dirty[profile.authorId] = value
        scheduleDrain()
    }

    fun query(ids: Collection<Long>): Map<Long, AuthorProfileDao.Profile> {
        val result = HashMap<Long, AuthorProfileDao.Profile>()
        val distinct = ids.filter { it > 0 }.distinct()
        for (chunk in distinct.chunked(400)) result.putAll(Runtime.authorProfileDaoOrNull()?.query(chunk).orEmpty())
        synchronized(this) { for (id in distinct) cache[id]?.let { result[id] = it.merge(result[id]) } }
        return result
    }

    @Synchronized fun flush() { scheduleDrain() }

    /** 合并同 UID 更新，最多一个排队任务；数据库未就绪时保留有界待写资料。 */
    private fun scheduleDrain() {
        if (draining || dirty.isEmpty() || Runtime.authorProfileDaoOrNull() == null) return
        draining = true
        worker.execute {
            while (true) {
                val next = synchronized(this) {
                    val dao = Runtime.authorProfileDaoOrNull()
                    val value = dirty.values.firstOrNull()
                    if (dao == null || value == null) { draining = false; null }
                    else { dirty.remove(value.authorId); dao to value }
                } ?: break
                next.first.upsert(next.second)
            }
        }
    }
}

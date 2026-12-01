package com.heihun.pixivplus.core.net

import com.heihun.pixivplus.core.util.ReflectUtil
import java.util.WeakHashMap

/** 宿主的多个 OkHttpClient（API/图片）可能共享连接池。弱引用去重，仅驱逐空闲连接。 */
object HostConnections {
    private val pools = WeakHashMap<Any, Unit>()

    fun noteClient(client: Any?) {
        if (client == null) return
        val pool = ReflectUtil.invoke(client, ReflectUtil.findMethod(client.javaClass, "connectionPool")) ?: return
        synchronized(pools) { pools[pool] = Unit }
    }

    /** 不调用 cancelAll、不清缓存/登录态、不关闭仍在使用的 socket。 */
    fun evictIdle(): Int {
        val snapshot = synchronized(pools) { pools.keys.toList() }
        return evict(snapshot)
    }

    internal fun evict(snapshot: List<Any>): Int {
        var count = 0
        for (pool in snapshot.distinct()) {
            val evict = ReflectUtil.findMethod(pool.javaClass, "evictAll") ?: continue
            try {
                evict.isAccessible = true
                evict.invoke(pool)
                count++
            } catch (_: Exception) { }
        }
        return count
    }
}

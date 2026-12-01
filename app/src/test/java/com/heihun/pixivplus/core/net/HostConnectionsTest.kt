package com.heihun.pixivplus.core.net

import com.heihun.pixivplus.feature.reconnect.ReconnectPolicy
import org.junit.Assert.*
import org.junit.Test

class HostConnectionsTest {
    class Pool {
        var evictions = 0
        var activeCancelled = false
        fun evictAll() { evictions++ }
        fun cancelAll() { activeCancelled = true }
    }
    class BrokenPool { fun evictAll() { error("failed") } }

    @Test fun `shared pools are evicted once without cancelling active work`() {
        val pool = Pool()
        assertEquals(1, HostConnections.evict(listOf(pool, pool)))
        assertEquals(1, pool.evictions)
        assertFalse(pool.activeCancelled)
    }
    @Test fun `missing and broken pools do not prevent other pools being evicted`() {
        val pool = Pool()
        assertEquals(1, HostConnections.evict(listOf(Any(), BrokenPool(), pool)))
        assertEquals(0, HostConnections.evict(emptyList()))
    }
    @Test fun `reconnect only retries the same active artwork`() {
        assertTrue(ReconnectPolicy.canRetry(123, 123, true))
        assertFalse(ReconnectPolicy.canRetry(123, 456, true))
        assertFalse(ReconnectPolicy.canRetry(123, null, true))
        assertFalse(ReconnectPolicy.canRetry(123, 123, false))
        assertFalse(ReconnectPolicy.canRetry(0, 0, true))
    }
}

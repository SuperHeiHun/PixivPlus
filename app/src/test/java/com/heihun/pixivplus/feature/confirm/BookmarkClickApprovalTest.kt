package com.heihun.pixivplus.feature.confirm

import org.junit.Assert.*
import org.junit.Test

class BookmarkClickApprovalTest {
    private val target = InteractionTarget("illust", 123, InteractionAction.BOOKMARK_ADD)

    @Test fun `one confirmation covers wrapper animation and inner bookmark without a second dialog`() {
        val approval = BookmarkClickApproval()
        val button = Any()
        var animations = 0
        var writes = 0
        var extraDialogs = 0
        val confirmed = {
            approval.replay(button, target) {
                animations++ // 包装器原逻辑只在确认回调内运行。
                if (approval.permits(button, target)) writes++ else extraDialogs++
            }
        }
        assertEquals(0, animations)
        assertEquals(0, writes)
        assertFalse(approval.permits(button, target))
        confirmed()
        assertEquals(1, animations)
        assertEquals(1, writes)
        assertEquals(0, extraDialogs)
        assertFalse(approval.permits(button, target))
    }

    @Test fun `cancelled confirmation never runs animation or bookmark operation`() {
        val approval = BookmarkClickApproval()
        val button = Any()
        var animations = 0
        var writes = 0
        val confirmed = { approval.replay(button, target) { animations++; writes++ } }
        val once = InteractionPolicy.Once()
        fun finish(confirm: Boolean) { if (confirm && once.consume()) confirmed() }
        finish(false)
        assertEquals(0, animations)
        assertEquals(0, writes)
        assertFalse(approval.permits(button, target))
    }

    @Test fun `authorization cannot be reused by another button work or direction`() {
        val approval = BookmarkClickApproval()
        val button = Any()
        approval.replay(button, target) {
            assertTrue(approval.permits(button, target))
            assertFalse(approval.permits(Any(), target))
            assertFalse(approval.permits(button, target.copy(id = 456)))
            assertFalse(approval.permits(button, target.copy(kind = "novel")))
            assertFalse(approval.permits(button, target.copy(action = InteractionAction.BOOKMARK_REMOVE)))
            assertFalse(approval.permits(button, null))
        }
    }

    @Test fun `remove bookmark wrapper also replays only once`() {
        val approval = BookmarkClickApproval()
        val button = Any()
        val remove = target.copy(action = InteractionAction.BOOKMARK_REMOVE)
        val once = InteractionPolicy.Once()
        var writes = 0
        repeat(2) {
            if (once.consume()) approval.replay(button, remove) {
                assertTrue(approval.permits(button, remove))
                writes++
            }
        }
        assertEquals(1, writes)
        assertFalse(approval.permits(button, remove))
    }

    @Test fun `host failure never leaves a bypass for later unconfirmed clicks`() {
        val approval = BookmarkClickApproval()
        val button = Any()
        try { approval.replay(button, target) { error("host failure") } } catch (_: IllegalStateException) { }
        assertFalse(approval.permits(button, target))
    }

    @Test fun `nested authorization restores outer scope and is isolated from other threads`() {
        val approval = BookmarkClickApproval()
        val button = Any()
        val nested = Any()
        approval.replay(button, target) {
            approval.replay(nested, target) {
                assertTrue(approval.permits(nested, target))
                assertFalse(approval.permits(button, target))
            }
            assertTrue(approval.permits(button, target))
            var otherThreadAllowed = true
            val thread = Thread { otherThreadAllowed = approval.permits(button, target) }
            thread.start()
            thread.join()
            assertFalse(otherThreadAllowed)
        }
        assertFalse(approval.permits(button, target))
    }
}

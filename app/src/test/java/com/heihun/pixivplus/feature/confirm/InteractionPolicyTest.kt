package com.heihun.pixivplus.feature.confirm

import com.heihun.pixivplus.core.config.ConfigKeys
import org.junit.Assert.*
import org.junit.Test

class InteractionPolicyTest {
    private val target = InteractionTarget("illust", 123, InteractionAction.BOOKMARK_ADD)

    @Test fun `master and all six dialog switches default off`() {
        assertFalse(ConfigKeys.INTERACTION_CONFIRM_ENABLED.defaultValue)
        assertEquals(6, InteractionAction.entries.size)
        assertEquals(6, InteractionAction.entries.map { it.configKey.name }.distinct().size)
        InteractionAction.entries.forEach { assertFalse(it.configKey.defaultValue) }
    }
    @Test fun `master and individual switch must both be enabled`() {
        assertFalse(InteractionPolicy.needsConfirmation(false, false))
        assertFalse(InteractionPolicy.needsConfirmation(false, true))
        assertFalse(InteractionPolicy.needsConfirmation(true, false))
        assertTrue(InteractionPolicy.needsConfirmation(true, true))
    }
    @Test fun `same target and direction can be replayed once`() {
        assertTrue(InteractionPolicy.canReplay(target, target.copy(), true))
        val once = InteractionPolicy.Once()
        assertTrue(once.consume())
        assertFalse(once.consume())
    }
    @Test fun `rebound rows changed state and vanished screens must not replay`() {
        assertFalse(InteractionPolicy.canReplay(target, target.copy(id = 456), true))
        assertFalse(InteractionPolicy.canReplay(target, target.copy(kind = "novel"), true))
        assertFalse(InteractionPolicy.canReplay(target, target.copy(action = InteractionAction.BOOKMARK_REMOVE), true))
        assertFalse(InteractionPolicy.canReplay(target, null, true))
        assertFalse(InteractionPolicy.canReplay(target, target, false))
        assertFalse(InteractionPolicy.canReplay(target.copy(id = 0), target.copy(id = 0), true))
    }
    @Test fun `three undo choices are independent from add choices`() {
        assertEquals(3, InteractionAction.entries.count { it.removing })
        assertEquals(3, InteractionAction.entries.count { !it.removing })
    }
}

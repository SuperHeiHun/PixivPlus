package com.heihun.pixivplus.feature.confirm

import com.heihun.pixivplus.core.util.ReflectUtil
import org.junit.Assert.*
import org.junit.Test

class BookmarkTargetReaderTest {
    // 与宿主 DEX 一致：状态方法名为 h0，没有 JADX 显示的 getIsBookmarked。
    private class Work(private val id: Long, private var isBookmarked: Boolean) {
        fun h0() = isBookmarked
        fun setBookmarked(value: Boolean) { isBookmarked = value }
    }

    @Test fun `obfuscated state getter does not bypass bookmark confirmation`() {
        val work = Work(123, false)
        assertNull(ReflectUtil.findMethod(work.javaClass, "getIsBookmarked"))
        assertNotNull(ReflectUtil.findMethod(work.javaClass, "h0"))
        assertEquals(InteractionTarget("illust", 123, InteractionAction.BOOKMARK_ADD),
            BookmarkTargetReader.read(work, "illust"))
    }

    @Test fun `bookmarked novels use independent remove confirmation`() {
        assertEquals(InteractionTarget("novel", 456, InteractionAction.BOOKMARK_REMOVE),
            BookmarkTargetReader.read(Work(456, true), "novel"))
    }

    @Test fun `state changes while dialog is open invalidate the original click`() {
        val work = Work(123, false)
        val expected = BookmarkTargetReader.read(work, "illust")!!
        work.setBookmarked(true)
        assertFalse(InteractionPolicy.canReplay(expected, BookmarkTargetReader.read(work, "illust"), true))
    }

    @Test fun `missing or invalid fields never produce a guessed operation`() {
        assertNull(BookmarkTargetReader.read(Any(), "illust"))
        assertNull(BookmarkTargetReader.read(Work(0, false), "illust"))
        assertNull(BookmarkTargetReader.read(Work(-1, true), "novel"))
    }
}

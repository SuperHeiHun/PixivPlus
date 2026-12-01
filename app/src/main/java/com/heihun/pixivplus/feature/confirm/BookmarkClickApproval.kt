package com.heihun.pixivplus.feature.confirm

/** 外层爱心动画与内层收藏点击共用一次确认，授权仅限同线程、同按钮、同目标/方向。 */
internal class BookmarkClickApproval {
    private data class Token(val button: Any, val target: InteractionTarget)
    private val current = ThreadLocal<Token?>()

    fun permits(button: Any, target: InteractionTarget?): Boolean {
        val token = current.get() ?: return false
        return token.button === button && token.target == target
    }

    fun <T> replay(button: Any, target: InteractionTarget, original: () -> T): T {
        val previous = current.get()
        current.set(Token(button, target))
        try {
            return original()
        } finally {
            if (previous == null) current.remove() else current.set(previous)
        }
    }
}

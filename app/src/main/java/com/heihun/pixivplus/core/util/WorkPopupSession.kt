package com.heihun.pixivplus.core.util

/** A nested invalid event masks its parent; another thread never inherits an event target. */
internal class WorkPopupScope<T> {
    class Frame<T>(val target: T?)
    private val frames = ThreadLocal<ArrayDeque<Frame<T>>>()
    fun enter(target: T?): Frame<T> = Frame(target).also {
        val stack = frames.get() ?: ArrayDeque<Frame<T>>().also(frames::set)
        stack.addLast(it)
    }
    fun current(): T? = frames.get()?.lastOrNull()?.target
    fun exit(frame: Frame<T>) {
        val stack = frames.get() ?: return
        if (stack.lastOrNull() !== frame) {
            frames.remove() // Unexpected hook ordering must not retain a stale target.
            return
        }
        stack.removeLast()
        if (stack.isEmpty()) frames.remove()
    }
}

/** Immutable index mapping: host items retain their exact positions and styled label objects. */
internal class WorkPopupItems<T>(original: List<CharSequence>, extra: List<T>, label: (T) -> CharSequence) {
    private val hostCount = original.size
    private val actions = extra.toList()
    val labels: Array<CharSequence> = (original.toList() + actions.map(label)).toTypedArray()
    fun isHostIndex(index: Int): Boolean = index in 0 until hostCount
    fun action(index: Int): T? = if (index >= hostCount) actions.getOrNull(index - hostCount) else null
}

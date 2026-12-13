package com.heihun.pixivplus.core.net

import java.util.Collections
import java.util.IdentityHashMap

/** 有界、按对象身份查找来源；调用方仅提供 Continuation 链及其直接页面引用。 */
internal object AuthorPreviewOrigin {
    fun belongs(origin: Any, isOwner: (Any) -> Boolean, children: (Any) -> List<Any>): Boolean {
        val visited = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
        val queue = ArrayDeque<Pair<Any, Int>>()
        queue.add(origin to 0)
        while (queue.isNotEmpty() && visited.size < 128) {
            val (node, depth) = queue.removeFirst()
            if (!visited.add(node)) continue
            if (isOwner(node)) return true
            if (depth < 16) children(node).take(32).forEach { queue.add(it to depth + 1) }
        }
        return false
    }
}

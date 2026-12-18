package com.heihun.pixivplus.core.net

import org.json.JSONArray
import org.json.JSONObject

/** 详情、已加载列表与网络响应共用同一套匹配语义。 */
internal data class FilterWork(
    val id: Long,
    val title: String? = null,
    val caption: String? = null,
    val description: String? = null,
    val authorId: Long? = null,
    val authorName: String? = null,
    val authorAccount: String? = null,
    val tags: List<Pair<String, String?>> = emptyList(),
    val totalViews: Long? = null,
    val totalBookmarks: Long? = null
) {
    fun matches(rules: FilterRules, previewAuthor: Long? = null, isSearchResponse: Boolean = false): Boolean = rules.matches(JSONObject().apply {
        put("title", title.orEmpty())
        put("caption", caption.orEmpty())
        put("description", description.orEmpty())
        totalViews?.let { put("total_view", it) }
        totalBookmarks?.let { put("total_bookmarks", it) }
        put("user", JSONObject().apply {
            put("id", authorId ?: 0L)
            put("name", authorName.orEmpty())
            put("account", authorAccount.orEmpty())
        })
        put("tags", JSONArray().apply {
            tags.forEach { (name, translated) -> put(JSONObject().apply {
                put("name", name); put("translated_name", translated.orEmpty())
            }) }
        })
    }, previewAuthor, isSearchResponse)
}

internal object DetailFilterPolicy {
    fun containsIdentity(items: List<*>, item: Any): Boolean = items.any { it === item }

    fun containsWorkId(items: List<*>, workId: Long, idOf: (Any?) -> Long?): Boolean =
        workId > 0L && items.any { idOf(it) == workId }

    /** 按切换方向查找，走到边界时退回反方向最近的可见项；不循环、不改分页数据。 */
    fun nextVisible(count: Int, selected: Int, direction: Int, blocked: (Int) -> Boolean): Int? {
        if (selected !in 0 until count || direction !in listOf(-1, 1) || !blocked(selected)) return null
        for (step in listOf(direction, -direction)) {
            var index = selected + step
            while (index in 0 until count) {
                if (!blocked(index)) return index
                index += step
            }
        }
        return null
    }

    /** 锚点被移除时先找后继，再找前驱；0 表示广告等非作品项。 */
    fun restoreIndex(oldIds: List<Long>, anchor: Int, newIds: List<Long>): Int? {
        if (newIds.isEmpty() || anchor !in oldIds.indices) return null
        val positions = HashMap<Long, Int>()
        newIds.forEachIndexed { index, id -> if (id > 0) positions.putIfAbsent(id, index) }
        for (index in anchor until oldIds.size) positions[oldIds[index]]?.let { return it }
        for (index in anchor - 1 downTo 0) positions[oldIds[index]]?.let { return it }
        return null
    }
}

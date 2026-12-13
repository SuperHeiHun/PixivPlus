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
    val tags: List<Pair<String, String?>> = emptyList()
) {
    fun matches(rules: FilterRules, previewAuthor: Long? = null): Boolean = rules.matches(JSONObject().apply {
        put("title", title.orEmpty())
        put("caption", caption.orEmpty())
        put("description", description.orEmpty())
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
    }, previewAuthor)
}

internal object DetailFilterPolicy {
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

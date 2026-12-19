package com.heihun.pixivplus.core.net

import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.util.PageImage
import org.json.JSONArray
import org.json.JSONObject

object PayloadProcessor {

    private const val LIST_KEY_ILLUSTS = "illusts"
    private const val LIST_KEY_NOVELS = "novels"
    private const val LIST_KEY_CONTENTS = "contents"
    private const val DETAIL_KEY_ILLUST = "illust"
    private const val DETAIL_KEY_NOVEL = "novel"

    @Volatile
    var rules: FilterRules = FilterRules.EMPTY

    @Volatile
    var historyEnabled: Boolean = false

    @Volatile
    var premiumEnabled: Boolean = false

    @Volatile
    var searchAutoPagingEnabled: Boolean = false

    @Volatile
    var captionFixEnabled: Boolean = false

    @Volatile
    var detailSink: ((JSONObject, String) -> Unit)? = null

    @Volatile
    var authorSink: ((Long, String?, String?, String?) -> Unit)? = null

    /** 简介索引更新回调（响应中出现更长简介时触发），供简介修复实时回填当前详情页。 */
    var captionSink: ((Long, String) -> Unit)? = null

    /** 异步预取被屏蔽简介的回调（立即返回，不阻塞响应线程），由简介修复注册。 */
    var captionPrefetcher: ((Long) -> Unit)? = null

    private const val TAG = "PayloadProcessor"

    private val counters = java.util.concurrent.atomic.AtomicLong(0)
    private val filteredCount = java.util.concurrent.atomic.AtomicLong(0)
    private val workIndex = java.util.concurrent.ConcurrentHashMap<Long, WorkInfo>()
    private val authorIndex = java.util.concurrent.ConcurrentHashMap<Long, Pair<String?, String?>>()
    private val captionIndex = java.util.concurrent.ConcurrentHashMap<Long, String>()

    data class WorkInfo(
        val id: Long,
        val type: String,
        val title: String?,
        val caption: String?,
        val tags: List<String>,
        val authorId: Long?,
        val authorName: String?,
        val thumbnail: String?,
        val pageCount: Int,
        val authorAccount: String? = null,
        val avatarUrl: String? = null,
        val width: Int = 0,
        val height: Int = 0,
        val originalUrl: String? = null,
        val pageImages: List<PageImage> = emptyList(),
        val totalView: Int = 0,
        val totalBookmarks: Int = 0,
        val totalComments: Int = 0,
        val isBookmarked: Boolean = false
    )

    fun lookupWork(id: Long): WorkInfo? = workIndex[id]

    fun lookupCaption(id: Long): String? {
        val indexed = workIndex[id]?.caption
        val cached = captionIndex[id]
        return when {
            indexed.isNullOrEmpty() -> cached
            cached.isNullOrEmpty() -> indexed
            cached.length > indexed.length -> cached
            else -> indexed
        }
    }

    fun rememberCaption(id: Long, caption: String?) {
        if (id <= 0L || caption.isNullOrEmpty()) return
        val previous = captionIndex[id]
        if (previous != null && previous.length >= caption.length) return
        if (captionIndex.size > 2000) captionIndex.clear()
        captionIndex[id] = caption
    }

    fun workIndexSize(): Int = workIndex.size

    fun process(text: String, previewAuthorId: Long? = null, isSearchResponse: Boolean = false): String? {
        if (text.isEmpty()) return null
        val needFilter = rules.hasRules && (
            text.contains("\"$LIST_KEY_ILLUSTS\"") ||
                text.contains("\"$LIST_KEY_NOVELS\"") ||
                text.contains("\"$LIST_KEY_CONTENTS\"")
            )

        val needHistory = historyEnabled && (text.contains("\"$DETAIL_KEY_ILLUST\":") || text.contains("\"$DETAIL_KEY_NOVEL\":"))
        val needPremium = premiumEnabled && text.contains("\"is_premium\"")
        val needIndex = (historyEnabled || authorSink != null || captionFixEnabled) && (
            text.contains("\"$LIST_KEY_ILLUSTS\"") ||
                text.contains("\"$LIST_KEY_NOVELS\"") ||
                text.contains("\"$LIST_KEY_CONTENTS\"")
            )
        if (!needFilter && !needHistory && !needPremium && !needIndex) {
            return try {
                val root = parseRoot(text) ?: return null
                collectBlockedAuthors(root)
                // 无标记负载只做简介注入检查；仅在实际改写时计数，保持「已处理」语义与测试契约一致。
                val fixed = fixDetailCaptionInRoot(root)
                if (!fixed) return null
                counters.incrementAndGet()
                root.toString()
            } catch (t: Throwable) {
                ModuleLog.w("PayloadProcessor", "process failed", t)
                null
            }
        }

        return try {
            val root = parseRoot(text) ?: return null
            var changed = false
            collectBlockedAuthors(root)
            if (needFilter) {
                changed = filterTree(root, previewAuthorId, isSearchResponse) || changed
            }
            if (needIndex) {
                indexWorks(root)
            }
            if (needHistory) {
                extractDetail(root)
            }
            if (needPremium) {
                changed = forcePremium(root) || changed
            }
            // 详情响应 caption 为空（外链屏蔽）时注入恢复的简介。
            val fixed = fixDetailCaptionInRoot(root)
            if (fixed) changed = true
            val processed = counters.incrementAndGet()
            if (processed <= 3L || processed % 10L == 0L) {
                ModuleLog.i("PayloadProcessor", "processed $processed payloads, filtered ${filteredCount.get()} item(s)")
            }
            if (changed) root.toString() else null
        } catch (t: Throwable) {
            ModuleLog.w("PayloadProcessor", "process failed", t)
            null
        }
    }

    /**
     * 详情响应 caption 为空（外链屏蔽）时：
     * - 本地索引已有简介（预取 / 此前 fetch 过）：0ms 注入，App 解析修改后响应自行渲染；
     * - 索引未命中：触发异步预取并放行原响应（页面不阻塞），简介由渲染层回填。
     */
    private fun fixDetailCaptionInRoot(root: Any): Boolean {
        if (!captionFixEnabled) return false
        if (root !is JSONObject) return false
        val illust = root.optJSONObject(DETAIL_KEY_ILLUST) ?: return false
        val id = illust.optLong("id", 0L)
        if (id <= 0L) return false
        if (illust.optString("caption").isNotEmpty()) return false
        val cached = lookupCaption(id)
        if (!cached.isNullOrEmpty()) {
            illust.put("caption", cached)
            ModuleLog.i(TAG, "detail caption injected from index id=$id captionLen=${cached.length}")
            return true
        }
        // 未命中：异步预取（不阻塞响应线程），完成后由渲染层回填当前详情页。
        try {
            captionPrefetcher?.invoke(id)
        } catch (t: Throwable) {
            ModuleLog.w(TAG, "caption prefetch kick failed id=$id", t)
        }
        return false
    }

    fun processedCount(): Long = counters.get()

    fun filteredCount(): Long = filteredCount.get()

    fun resetCounters() {
        counters.set(0L)
        filteredCount.set(0L)
    }

    private fun parseRoot(text: String): Any? {
        val trimmed = text.trimStart()
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return null
        return if (trimmed.startsWith("[")) JSONArray(text) else JSONObject(text)
    }

    private fun filterTree(node: Any, previewAuthorId: Long?, isSearchResponse: Boolean): Boolean {
        var changed = false
        when (node) {
            is JSONObject -> {
                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = node.opt(key)
                    if (value is JSONArray && isListKey(key)) {
                        changed = filterArray(value, previewAuthorId, isSearchResponse) || changed
                    } else if (value != null) {
                        changed = filterTree(value, previewAuthorId, isSearchResponse) || changed
                    }
                }
            }
            is JSONArray -> {
                for (index in 0 until node.length()) {
                    val value = node.opt(index)
                    if (value != null) changed = filterTree(value, previewAuthorId, isSearchResponse) || changed
                }
            }
        }
        return changed
    }

    private fun isListKey(key: String): Boolean {
        return key == LIST_KEY_ILLUSTS || key == LIST_KEY_NOVELS || key == LIST_KEY_CONTENTS
    }

    private fun filterArray(array: JSONArray, previewAuthorId: Long?, isSearchResponse: Boolean): Boolean {
        var changed = false
        var index = array.length() - 1
        while (index >= 0) {
            val item = array.opt(index)
            if (item is JSONObject && matchesItem(item, previewAuthorId, isSearchResponse)) {
                array.remove(index)
                changed = true
                filteredCount.incrementAndGet()
            }
            index--
        }
        if (changed) {
            ModuleLog.i("PayloadProcessor", "filtered ${array.length()} remaining items, rules=${rules.describe()}")
        }
        return changed
    }

    private fun matchesItem(item: JSONObject, previewAuthorId: Long?, isSearchResponse: Boolean): Boolean {
        if (item.has("thumbnails")) return rules.matchesContent(item, previewAuthorId, isSearchResponse)
        return rules.matches(item, previewAuthorId, isSearchResponse)
    }

    /** 只提取被屏蔽作者的资料，不把被过滤作品完整索引到历史缓存。 */
    private fun collectBlockedAuthors(node: Any) {
        if (rules.authors.isEmpty()) return
        when (node) {
            is JSONObject -> {
                if (rules.matchesAuthor(node)) {
                    val model = node.optJSONObject("app_model") ?: node
                    val user = node.optJSONObject("user") ?: model.optJSONObject("user")
                    val id = user?.optLong("id")?.takeIf { it > 0 } ?: node.optLong("user_id").takeIf { it > 0 }
                        ?: model.optLong("user_id").takeIf { it > 0 }
                    if (id != null) com.heihun.pixivplus.core.db.AuthorProfiles.remember(
                        com.heihun.pixivplus.core.db.AuthorProfileDao.Profile(id,
                            user?.optString("name")?.ifBlank { null } ?: node.optString("user_name").ifBlank { null }
                                ?: model.optString("user_name").ifBlank { null },
                            user?.optString("account")?.ifBlank { null },
                            user?.optJSONObject("profile_image_urls")?.optString("medium")?.ifBlank { null }))
                }
                val keys = node.keys()
                while (keys.hasNext()) node.opt(keys.next())?.let { collectBlockedAuthors(it) }
            }
            is JSONArray -> for (index in 0 until node.length()) node.opt(index)?.let { collectBlockedAuthors(it) }
        }
    }

    private fun forcePremium(node: Any): Boolean {
        var changed = false
        when (node) {
            is JSONObject -> {
                if (node.has("is_premium") && !node.optBoolean("is_premium", false)) {
                    node.put("is_premium", true)
                    changed = true
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val value = node.opt(keys.next())
                    if (value != null) changed = forcePremium(value) || changed
                }
            }
            is JSONArray -> {
                for (index in 0 until node.length()) {
                    val value = node.opt(index)
                    if (value != null) changed = forcePremium(value) || changed
                }
            }
        }
        return changed
    }

    private fun extractDetail(root: Any) {
        if (root !is JSONObject) return
        val sink = detailSink ?: return
        val illust = root.optJSONObject(DETAIL_KEY_ILLUST)
        if (illust != null && looksLikeWork(illust)) {
            sink(illust, illust.optString("type", "illust"))
            return
        }
        val novel = root.optJSONObject(DETAIL_KEY_NOVEL)
        if (novel != null && looksLikeWork(novel)) {
            sink(novel, "novel")
        }
    }

    private fun looksLikeWork(item: JSONObject): Boolean {
        if (!item.has("id")) return false
        return item.has("image_urls") || item.has("page_count")
    }

    private fun indexWorks(root: Any?) {
        when (root) {
            is JSONObject -> {
                root.optJSONArray(LIST_KEY_CONTENTS)?.let { array ->
                    for (index in 0 until array.length()) {
                        val entry = array.optJSONObject(index) ?: continue
                        val thumbnails = entry.optJSONArray("thumbnails") ?: continue
                        for (itemIndex in 0 until thumbnails.length()) {
                            indexWork(thumbnails.optJSONObject(itemIndex))
                        }
                    }
                }
                root.optJSONArray(LIST_KEY_ILLUSTS)?.let { array ->
                    for (index in 0 until array.length()) indexWork(array.optJSONObject(index))
                }
                root.optJSONArray(LIST_KEY_NOVELS)?.let { array ->
                    for (index in 0 until array.length()) indexWork(array.optJSONObject(index))
                }
            }
            is JSONArray -> {
                for (index in 0 until root.length()) indexWork(root.optJSONObject(index))
            }
        }
    }

    private fun indexWork(item: JSONObject?) {
        if (item == null) return
        val model = item.optJSONObject("app_model") ?: item
        val id = item.optLong("id", model.optLong("id", 0L))
        if (id <= 0L) return
        val rawType = item.optString("type", model.optString("type", "illust"))
        val type = when (rawType.lowercase()) {
            "manga" -> "MANGA"
            "novel" -> "NOVEL"
            else -> "ILLUST"
        }
        val title = item.optString("title").ifEmpty { model.optString("title") }.ifEmpty { null }
        val caption = item.optString("description").ifEmpty { item.optString("caption") }
            .ifEmpty { model.optString("caption") }.ifEmpty { null }
        val tags = collectTags(item.optJSONArray("tags")).ifEmpty { collectTags(model.optJSONArray("tags")) }
        val user = item.optJSONObject("user") ?: model.optJSONObject("user")
        val authorId = item.optLong("user_id", 0L).takeIf { it > 0L }
            ?: user?.optLong("id", 0L)?.takeIf { it > 0L }
        val authorName = item.optString("user_name").ifEmpty { user?.optString("name").orEmpty() }.ifEmpty { null }
        val authorAccount = user?.optString("account")?.ifEmpty { null }
        val avatar = user?.optJSONObject("profile_image_urls")?.optString("medium")?.ifEmpty { null }
        val existing = workIndex[id]
        if (authorId != null && (authorAccount != null || avatar != null)) {
            val previous = authorIndex[authorId]
            if (previous == null || previous.first != authorAccount || previous.second != avatar) {
                authorIndex[authorId] = authorAccount to avatar
                try {
                    authorSink?.invoke(authorId, authorName, authorAccount, avatar)
                } catch (_: Throwable) {
                }
            }
        }
        val thumbnail = pickThumbnail(item) ?: pickThumbnail(model)
        val pageCount = item.optInt("page_count", model.optInt("page_count", 0))
        val width = item.optInt("width", model.optInt("width", 0))
        val height = item.optInt("height", model.optInt("height", 0))
        val originalUrl = singlePageUrl(item) ?: singlePageUrl(model)
        val pageImages = PageImageCodec.fromJson(
            item.optJSONArray("meta_pages") ?: model.optJSONArray("meta_pages")
        )
        val totalView = statInt(item, model, "total_view") ?: existing?.totalView ?: 0
        val totalBookmarks = statInt(item, model, "total_bookmarks") ?: existing?.totalBookmarks ?: 0
        val totalComments = statInt(item, model, "total_comments") ?: existing?.totalComments ?: 0
        val isBookmarked = statBoolean(item, model, "is_bookmarked") ?: existing?.isBookmarked ?: false
        if (workIndex.size > 2000) workIndex.clear()
        workIndex[id] = WorkInfo(
            id = id,
            type = type,
            title = title,
            caption = caption,
            tags = tags,
            authorId = authorId,
            authorName = authorName,
            thumbnail = thumbnail,
            pageCount = pageCount,
            authorAccount = authorAccount ?: existing?.authorAccount,
            avatarUrl = avatar ?: existing?.avatarUrl,
            width = if (width > 0) width else (existing?.width ?: 0),
            height = if (height > 0) height else (existing?.height ?: 0),
            originalUrl = originalUrl ?: existing?.originalUrl,
            pageImages = pageImages.ifEmpty { existing?.pageImages.orEmpty() },
            totalView = totalView,
            totalBookmarks = totalBookmarks,
            totalComments = totalComments,
            isBookmarked = isBookmarked
        )
        if (!caption.isNullOrEmpty() && captionSink != null) {
            val previousCaption = existing?.caption
            if (previousCaption.isNullOrEmpty() || caption.length > previousCaption.length) {
                try {
                    captionSink?.invoke(id, caption)
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun singlePageUrl(item: JSONObject): String? {
        val holder = item.optJSONObject("meta_single_page") ?: return null
        return PageImageCodec.stringOrNull(holder, "original_image_url")
    }

    private fun statInt(item: JSONObject, model: JSONObject, key: String): Int? {
        if (item.has(key)) return item.optInt(key, 0).coerceAtLeast(0)
        if (model !== item && model.has(key)) return model.optInt(key, 0).coerceAtLeast(0)
        return null
    }

    private fun statBoolean(item: JSONObject, model: JSONObject, key: String): Boolean? {
        if (item.has(key)) return item.optBoolean(key, false)
        if (model !== item && model.has(key)) return model.optBoolean(key, false)
        return null
    }

    private fun collectTags(array: JSONArray?): List<String> {
        if (array == null || array.length() == 0) return emptyList()
        val names = ArrayList<String>()
        for (index in 0 until array.length()) {
            val tag = array.optJSONObject(index) ?: continue
            val name = tag.optString("name")
            if (name.isNotEmpty() && !names.contains(name)) names.add(name)
        }
        return names
    }

    private fun pickThumbnail(item: JSONObject): String? {
        for (holder in listOf("image_urls", "cover_image_urls")) {
            val urls = item.optJSONObject(holder) ?: continue
            for (name in listOf("medium", "square_medium", "large")) {
                val value = urls.optString(name)
                if (value.isNotEmpty()) return value
            }
        }
        val pages = item.optJSONArray("pages") ?: return null
        for (index in 0 until pages.length()) {
            val page = pages.optJSONObject(index) ?: continue
            val urls = page.optJSONObject("urls") ?: continue
            val keys = urls.keys()
            var fallback: String? = null
            while (keys.hasNext()) {
                val key = keys.next()
                val value = urls.optString(key)
                if (value.isEmpty()) continue
                if (key.contains("360")) return value
                if (fallback == null) fallback = value
            }
            if (fallback != null) return fallback
        }
        return null
    }
}

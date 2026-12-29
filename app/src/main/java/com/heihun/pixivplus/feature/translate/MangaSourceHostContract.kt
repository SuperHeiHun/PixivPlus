package com.heihun.pixivplus.feature.translate

import com.heihun.pixivplus.core.media.MediaModels
import com.heihun.pixivplus.core.util.ReflectUtil as R

/** Only provided native original URLs; no thumbnail guessing or metadata network fallback. */
internal data class MangaSourceHostContract(val illust: String, val id: String, val count: String,
    val type: String, val single: String, val pages: String, val singleClass: String,
    val singleUrl: String, val pageClass: String, val pageUrls: String, val urlsClass: String, val original: String) {
    fun read(work: Any, index: Int): MangaSource? = runCatching {
        if (work.javaClass.name != illust) return null
        val workId = R.readField(work, id) as? Long ?: return null
        val total = R.readField(work, count) as? Int ?: return null
        val kind = R.readField(work, type) as? String ?: return null
        if (workId <= 0 || total !in 1..1000 || index !in 0 until total || kind !in setOf("illust", "manga")) return null
        val urls = if (total == 1) {
            val metadata = R.readField(work, single)?.takeIf { it.javaClass.name == singleClass } ?: return null
            listOf(R.readField(metadata, singleUrl) as? String ?: return null)
        } else {
            val metadata = R.readField(work, pages) as? List<*> ?: return null
            if (metadata.size != total) return null
            metadata.map { page ->
                if (page?.javaClass?.name != pageClass) return null
                val images = R.readField(page, pageUrls)?.takeIf { it.javaClass.name == urlsClass } ?: return null
                R.readField(images, original) as? String ?: return null
            }
        }
        MangaSource(workId, urls.map(MediaModels::requireImageUrl), index)
    }.getOrNull()

    companion object {
        private const val E = "jp.pxv.android.domain.commonentity."
        fun forHost(name: String, code: Long): MangaSourceHostContract? = when {
            name == "6.192.1" && code == 67458L -> MangaSourceHostContract(E + "PixivIllust", "id", "pageCount", "type",
                "metaSinglePage", "metaPages", E + "PixivMetaPageUrl", "originalImageUrl",
                E + "PixivMetaPage", "imageUrls", E + "dto.MetaPageImageUrlsApiModel", "original")
            name == "6.208.0" && code == 71335L -> MangaSourceHostContract("bk7", "a", "l", "r", "u", "v",
                "ul7", "a", "rl7", "a", "tr5", "d")
            else -> null
        }
    }
}

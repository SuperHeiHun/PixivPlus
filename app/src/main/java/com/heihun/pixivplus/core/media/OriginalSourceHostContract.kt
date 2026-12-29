package com.heihun.pixivplus.core.media

import com.heihun.pixivplus.core.util.ReflectUtil as R

/** Original-download metadata, including previews. Never guesses an original from a thumbnail. */
internal data class OriginalSourceHostContract(
    val illust: String, val id: String, val count: String, val kind: String,
    val single: String, val pages: String, val image: String,
    val singleClass: String, val singleUrl: String, val pageClass: String, val pageUrls: String,
    val urlsClass: String, val original: String, val imageClass: String, val medium: String, val large: String,
) {
    fun matches(work: Any?, expectedId: Long): Boolean = expectedId > 0 && work?.javaClass?.name == illust &&
        R.readField(work, id) == expectedId

    fun read(work: Any?, expectedId: Long): List<OriginalImage>? = runCatching {
        if (!matches(work, expectedId)) return null
        val total = R.readField(work, count) as? Int ?: return null
        if (total !in 1..1000 || R.readField(work, kind) !in setOf("illust", "manga", "ugoira")) return null
        val metadata = R.readField(work, pages) as? List<*>
        fun pageUrls(page: Any?): Any? = page?.takeIf { it.javaClass.name == pageClass }
            ?.let { R.readField(it, this.pageUrls) }?.takeIf { it.javaClass.name == urlsClass }
        if (total == 1) {
            val first = metadata?.firstOrNull()?.let(::pageUrls)
            val single = R.readField(work, single)?.takeIf { it.javaClass.name == singleClass }
            val raw = (R.readField(single, singleUrl) as? String)?.takeIf { it.isNotBlank() }
                ?: R.readField(first, original) as? String ?: return null
            val top = R.readField(work, image)?.takeIf { it.javaClass.name == imageClass }
            return listOf(OriginalImage(1, MediaModels.requireImageUrl(raw), preview(top) ?: preview(first)))
        }
        if (metadata == null || metadata.size != total) return null
        metadata.mapIndexed { index, page ->
            val urls = pageUrls(page) ?: return null
            val raw = R.readField(urls, original) as? String ?: return null
            OriginalImage(index + 1, MediaModels.requireImageUrl(raw), preview(urls))
        }
    }.getOrNull()

    private fun preview(urls: Any?): String? = sequenceOf(medium, large).mapNotNull {
        (R.readField(urls, it) as? String)?.let { raw -> runCatching { MediaModels.requireImageUrl(raw) }.getOrNull() }
    }.firstOrNull()

    companion object {
        private const val E = "jp.pxv.android.domain.commonentity."
        fun forHost(name: String, code: Long): OriginalSourceHostContract? = when {
            name == "6.192.1" && code == 67458L -> OriginalSourceHostContract(E + "PixivIllust", "id", "pageCount", "type",
                "metaSinglePage", "metaPages", "imageUrls", E + "PixivMetaPageUrl", "originalImageUrl",
                E + "PixivMetaPage", "imageUrls", E + "dto.MetaPageImageUrlsApiModel", "original",
                E + "dto.ImageUrlsApiModel", "medium", "large")
            name == "6.208.0" && code == 71335L -> OriginalSourceHostContract("bk7", "a", "l", "r", "u", "v", "c",
                "ul7", "a", "rl7", "a", "tr5", "d", "kg4", "a", "b")
            else -> null
        }
    }
}

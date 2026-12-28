package com.heihun.pixivplus.feature.translate

import com.heihun.pixivplus.core.imagetranslate.MangaPage

internal class PageBinding(private val view: Any, private val drawable: Any, private val index: Int) {
    fun matches(view: Any, drawable: Any?, index: Int) =
        this.view === view && this.drawable === drawable && this.index == index
}

/** Session-local index. Empty pages have no disk entry; keep them even after tile eviction. */
internal class MangaResults(private val limit: Long = 16L * 1024 * 1024) {
    class Result(val key: String, val empty: Boolean)
    private val completed = mutableMapOf<Int, Result>()
    private val recent = LinkedHashMap<Result, Pair<MangaPage, Long>>(8, .75f, true)
    private var bytes = 0L

    @Synchronized fun record(index: Int, key: String, page: MangaPage) {
        val result = Result(key, page.tiles.isEmpty())
        completed.put(index, result)?.let { bytes -= recent.remove(it)?.second ?: 0L }
        if (!result.empty) remember(result, page)
    }

    @Synchronized fun get(index: Int) = completed[index]
    @Synchronized fun page(result: Result) = recent[result]?.first

    @Synchronized fun remember(result: Result, page: MangaPage,
                               size: Long = page.tiles.sumOf { it.image.allocationByteCount.toLong() }) {
        bytes -= recent.put(result, page to size)?.second ?: 0L
        bytes += size
        while (bytes > limit || recent.size > 6) {
            bytes -= recent.remove(recent.keys.first())!!.second
        }
    }
}

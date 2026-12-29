package com.heihun.pixivplus.feature.translate

import android.app.Activity
import android.widget.ImageView
import com.heihun.pixivplus.core.Host
import java.util.WeakHashMap

internal data class MangaSource(val id: Long, val urls: List<String>, val index: Int) {
    val version get() = urls[index]

    companion object {
        private data class Cached(val contract: MangaSourceHostContract, val source: MangaSource)
        private val works = WeakHashMap<Any, Cached>()
        @Suppress("DEPRECATION")
        fun resolve(activity: Activity, image: ImageView): MangaSource? = runCatching {
            if (activity.javaClass.name != ImageTranslation.FULLSCREEN) return null
            val contract = MangaSourceHostContract.forHost(Host.versionName, Host.versionCode) ?: return null
            val work = activity.intent.extras?.get("KEY_ILLUST") ?: return null
            val index = image.tag as? Int ?: return null
            // Native work models are immutable; never parse every original URL on each pre-draw.
            val cached = works[work]?.takeIf { it.contract == contract } ?: contract.read(work, 0)
                ?.let { Cached(contract, it).also { value -> works[work] = value } } ?: return null
            cached.source.takeIf { index in it.urls.indices }?.copy(index = index)
        }.getOrNull()
    }
}

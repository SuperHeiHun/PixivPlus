package com.heihun.pixivplus.core.imagetranslate

import com.heihun.pixivplus.core.config.ConfigKeys as K
import com.heihun.pixivplus.core.config.ConfigStore
import java.io.File

internal enum class OcrMode(val version: String?, val nar: Boolean) {
    BEST(JapaneseModels.BEST, false), FAST(JapaneseModels.FAST, false), NAR(null, true),
    BEST_NAR(JapaneseModels.BEST, true), FAST_NAR(JapaneseModels.FAST, true);

    fun ready(root: File) = (version == null || JapaneseModels.ready(root, version)) && (!nar || NarModels.ready(root))

    val cacheId get() = if (nar) "${version ?: "nar-bubbles-v2"}:${NarModels.REVISION}" else requireNotNull(version)

    companion object {
        fun selected(root: File, store: ConfigStore): OcrMode {
            val saved = store.get(K.MANGA_OCR_MODE)
            entries.firstOrNull { it.name == saved }?.let { return it }
            val installed = JapaneseModels.version(root)
            if (installed == null && NarModels.ready(root)) return NAR
            val fallback = store.get(K.MANGA_NAR) && NarModels.ready(root)
            return entries.first { it.version == (installed ?: JapaneseModels.BEST) && it.nar == fallback }
        }
    }
}

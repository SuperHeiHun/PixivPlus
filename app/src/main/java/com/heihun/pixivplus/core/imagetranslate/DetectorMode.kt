package com.heihun.pixivplus.core.imagetranslate

import com.heihun.pixivplus.core.config.ConfigKeys as K
import com.heihun.pixivplus.core.config.ConfigStore
import java.io.File

internal enum class DetectorMode(val cacheId: String) {
    NONE("none"), PADDLE("db-v1:${PaddleDetector.REVISION}"), D("mtd-v0-1024-v1:${MangaDetector.REVISION}");

    fun ready(root: File) = when (this) {
        NONE -> true
        PADDLE -> PaddleDetector.pack.ready(root)
        D -> MangaDetector.pack.ready(root)
    }

    companion object {
        fun selected(store: ConfigStore): DetectorMode = when (store.get(K.MANGA_DETECTOR)) {
            "D" -> D
            "NONE" -> NONE
            "PADDLE" -> PADDLE
            else -> if (store.get(K.MANGA_DETECT)) PADDLE else NONE
        }
        fun active(root: File, store: ConfigStore) = selected(store).takeIf { it.ready(root) } ?: NONE
    }
}

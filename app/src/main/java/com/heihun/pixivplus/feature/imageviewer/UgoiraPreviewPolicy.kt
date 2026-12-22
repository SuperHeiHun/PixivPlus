package com.heihun.pixivplus.feature.imageviewer

internal object UgoiraPreviewPolicy {
    fun url(id: Long) = "pixivplus-ugoira:$id"

    fun matches(id: Long, position: Int, urls: List<*>?): Boolean =
        id > 0 && position == 0 && urls == listOf(url(id))
}

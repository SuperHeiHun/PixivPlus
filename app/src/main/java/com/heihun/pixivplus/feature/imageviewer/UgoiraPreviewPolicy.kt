package com.heihun.pixivplus.feature.imageviewer

internal object UgoiraPreviewPolicy {
    fun foreground(width: Int, visibleWidth: Int): Boolean =
        width > 0 && visibleWidth.toLong() * 10 >= width.toLong() * 9

    fun url(id: Long) = "pixivplus-ugoira:$id"

    fun matches(id: Long, position: Int, urls: List<*>?): Boolean =
        id > 0 && position == 0 && urls == listOf(url(id))
}

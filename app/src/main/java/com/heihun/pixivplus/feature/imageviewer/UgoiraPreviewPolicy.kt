package com.heihun.pixivplus.feature.imageviewer

internal object UgoiraPreviewPolicy {
    fun frame(index: Int, count: Int): Int = if (count > 0) Math.floorMod(index, count) else 0

    fun adjacent(current: Int, candidate: Int, size: Int): Boolean =
        current in 0 until size && candidate in 0 until size && kotlin.math.abs(current.toLong() - candidate) == 1L

    fun loadTarget(current: Int, candidate: Int, size: Int): Boolean =
        current in 0 until size && candidate in 0 until size &&
            (current == candidate || adjacent(current, candidate, size))

    fun foreground(width: Int, visibleWidth: Int): Boolean =
        width > 0 && visibleWidth.toLong() * 10 >= width.toLong() * 9

    fun url(id: Long) = "pixivplus-ugoira:$id"

    fun matches(id: Long, position: Int, urls: List<*>?): Boolean =
        id > 0 && position == 0 && urls == listOf(url(id))
}

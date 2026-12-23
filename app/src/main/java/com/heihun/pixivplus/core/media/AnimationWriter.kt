package com.heihun.pixivplus.core.media

internal interface AnimationWriter : java.io.Closeable {
    fun addFrame(rgb: IntArray, delayMs: Int)
    fun finish()
    override fun close() = Unit
}

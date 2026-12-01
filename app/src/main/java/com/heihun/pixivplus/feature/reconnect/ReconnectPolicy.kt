package com.heihun.pixivplus.feature.reconnect

object ReconnectPolicy {
    fun canRetry(expectedId: Long, currentId: Long?, active: Boolean) =
        active && expectedId > 0 && expectedId == currentId
}

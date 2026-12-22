package com.heihun.pixivplus.feature.imageviewer

/** Maximum zoom is relative to the fitted image, not its original pixel size. */
object ImageViewerPolicy {
    const val DEFAULT_MAX = 5f
    fun normalize(value: String): String = (value.toFloatOrNull()?.takeIf { it.isFinite() }
        ?.coerceIn(2f, 20f) ?: DEFAULT_MAX).toString()

    fun autoLoad(enabled: Boolean, wifi: Boolean, mobile: Boolean, hasWifi: Boolean, hasMobile: Boolean): Boolean =
        enabled && when {
            hasWifi -> wifi
            hasMobile -> mobile
            else -> false
        }
}

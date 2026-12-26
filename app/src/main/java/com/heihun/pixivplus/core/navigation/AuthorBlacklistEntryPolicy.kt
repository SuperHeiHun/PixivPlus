package com.heihun.pixivplus.core.navigation

/** 非导出、standard 的宿主壳只在带有完整模块标记时替换；普通宿主「关于」不受影响。 */
internal object AuthorBlacklistEntryPolicy {
    const val HOST = "jp.pxv.android"
    const val STUB = "jp.pxv.android.feature.about.AboutActivity"
    const val ACTION = "com.heihun.pixivplus.action.AUTHOR_BLACKLIST"
    const val EXTRA = "pixivplus_author_blacklist_activity"
    const val MARKER = "author-blacklist-v1"
    const val IMAGE_ACTION = "com.heihun.pixivplus.action.IMAGE_TRANSLATION"
    const val IMAGE_MARKER = "image-translation-v1"
    const val IMAGE_EXTRA = "pixivplus_image_translation_activity"

    fun matches(className: String?, componentPackage: String?, componentClass: String?,
        action: String?, marker: () -> String?, hasData: Boolean, hasSelector: Boolean, image: Boolean = false): Boolean =
        className == STUB && componentPackage == HOST && componentClass == STUB &&
            action == (if (image) IMAGE_ACTION else ACTION) && !hasData && !hasSelector &&
            // Intent extras 可能含宿主自定义 Parcelable；普通页面绝不能提前触发反序列化。
            try { marker() == (if (image) IMAGE_MARKER else MARKER) } catch (_: Exception) { false }
}

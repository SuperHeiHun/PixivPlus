package com.heihun.pixivplus.core.navigation

/** 非导出、standard 的宿主壳只在带有完整模块标记时替换；普通宿主「关于」不受影响。 */
internal object AuthorBlacklistEntryPolicy {
    const val HOST = "jp.pxv.android"
    const val STUB = "jp.pxv.android.feature.about.AboutActivity"
    const val ACTION = "com.heihun.pixivplus.action.AUTHOR_BLACKLIST"
    const val EXTRA = "pixivplus_author_blacklist_activity"
    const val MARKER = "author-blacklist-v1"

    fun matches(className: String?, componentPackage: String?, componentClass: String?,
        action: String?, marker: String?, hasData: Boolean, hasSelector: Boolean): Boolean =
        className == STUB && componentPackage == HOST && componentClass == STUB &&
            action == ACTION && marker == MARKER && !hasData && !hasSelector
}

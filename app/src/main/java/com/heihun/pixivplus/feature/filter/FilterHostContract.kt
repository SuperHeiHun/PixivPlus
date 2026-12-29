package com.heihun.pixivplus.feature.filter

/** Only exact, locally verified APK pairs may use these obfuscated contracts. */
internal data class FilterHostContract(
    val fragment: String, val navigator: String, val navigatorParameters: List<String>,
    val detailBase: String, val pagerField: String, val illustField: String, val toolbarField: String,
    val illustClass: String, val captionMethod: String, val captionParameters: List<String>,
    val listAdapter: String, val rebuild: String,
    val retrofitCall: String, val createCall: String, val continuation: String,
    val profileModel: String, val profileModelClass: String, val profileUid: String,
    val userClass: String, val tagClass: String
) {
    fun isListAdapter(type: Class<*>): Boolean = generateSequence(type) { it.superclass }
        .any { it.name == listAdapter || it.name == "defpackage.$listAdapter" }

    companion object {
        private const val ENTITY = "jp.pxv.android.domain.commonentity."
        private const val SCREEN = ENTITY + "BrowsingHistoryScreen"
        private const val VIA = "jp.pxv.android.core.analytics.firebase.event.property.ComponentVia"
        private val legacy = FilterHostContract("a44", "c44",
            listOf("android.content.Context", "java.util.List", "int", "td", "java.lang.String", VIA, "ph", SCREEN),
            "xd0", "i", "L", "o", ENTITY + "PixivIllust", "setIllust", listOf(ENTITY + "PixivIllust"),
            "f83", "j", "bo6", "a", "bm1", "m", "lja", "s", ENTITY + "PixivUser", ENTITY + "PixivTag")
        private val current = FilterHostContract("u94", "x94",
            listOf("android.content.Context", "java.util.List", "int", "md", "java.lang.String", VIA, "xg", SCREEN),
            "if0", "h", "K", "t", "bk7", "h",
            listOf("bk7", "xg", "jp.pxv.android.feature.component.translation.TranslationDisplay"),
            "ae3", "n", "o47", "b", "ie0", "n", "t9b", "r", "oo7", "ao7")

        fun forHost(versionName: String, versionCode: Long): FilterHostContract? = when {
            versionName == "6.192.1" && versionCode == 67458L -> legacy
            versionName == "6.208.0" && versionCode == 71335L -> current
            else -> null
        }
    }
}

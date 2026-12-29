package com.heihun.pixivplus.adapt

/** APK-specific contracts, verified from local DEX declarations and method bodies. */
internal data class HostVersionProfile(
    val menuClass: String,
    val menuChanged: String,
    val visibleItems: String,
    val zoomController: String,
    val imageLoaded: String,
    val imageLoadedMethod: String,
    val detailBase: String,
    val detailPagerField: String,
    val workBindings: List<WorkBinding> = emptyList(),
    val caption: CaptionView = CaptionView("f", "e", "e", "c", false,
        "jp.pxv.android.domain.commonentity.PixivIllust"),
    val copyId: CopyId = CopyId("a44", "L", "o", "B", "s",
        "jp.pxv.android.domain.commonentity.PixivNovel", "jp.pxv.android.domain.commonentity.PixivUser", false, "q")
) {
    data class WorkBinding(val owner: String, val method: String, val parameters: List<String>, val workType: String)
    data class CaptionView(val entity: String, val binding: String, val text: String,
        val render: String, val renderHasTranslationFlag: Boolean, val illustClass: String)
    data class CopyId(val fragment: String, val illustField: String, val toolbarField: String,
        val refreshMethod: String, val authorTarget: String, val novelClass: String,
        val userClass: String, val authorFromAdapter: Boolean, val novelTarget: String)

    companion object {
        private val legacy = HostVersionProfile("qh5", "p", "l", "q17", "q94", "d", "xd0", "i")
        private val current = HostVersionProfile("aq5", "r", "n", "zh7", "vf4", "c", "if0", "h", listOf(
            WorkBinding("jp.pxv.android.feature.component.androidview.DetailCaptionAndTagsView", "h",
                listOf("bk7", "xg", "jp.pxv.android.feature.component.translation.TranslationDisplay"), "ILLUST"),
            WorkBinding("jp.pxv.android.feature.novelviewer.noveltext.NovelTextActivity", "D", listOf("gm7"), "NOVEL")
        ), CaptionView("l", "k", "f", "b", true, "bk7"),
            CopyId("u94", "K", "t", "g0", "r", "gm7", "oo7", true, "p"))

        fun forHost(versionName: String, versionCode: Long): HostVersionProfile? = when {
            versionName == "6.192.1" && versionCode == 67458L -> legacy
            versionName == "6.208.0" && versionCode == 71335L -> current
            else -> null
        }
    }
}

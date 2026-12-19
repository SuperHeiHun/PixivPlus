package com.heihun.pixivplus.feature.badge

/** 根据宿主作品字段选择 WEB 风格角标；不修改宿主数据。 */
object IllustBadgePolicy {
    const val LABEL_R18 = "R-18"
    const val LABEL_R18G = "R-18G"
    const val LABEL_AI = "AI"

    private const val X_RESTRICT_NONE = 0
    private const val X_RESTRICT_R18 = 1
    private const val X_RESTRICT_R18G = 2
    private const val ILLUST_AI_GENERATED = 2

    fun restrictedLabel(xRestrict: Int): String? = when (xRestrict) {
        X_RESTRICT_R18 -> LABEL_R18
        X_RESTRICT_R18G -> LABEL_R18G
        X_RESTRICT_NONE -> null
        else -> null
    }

    /** Pixiv 作品接口中 illust_ai_type 为 2 表示 AI 生成作品，0/1 不是 AI 作品。 */
    fun isAiGenerated(illustAiType: Int): Boolean = illustAiType == ILLUST_AI_GENERATED

    fun shouldShow(enabled: Boolean, covered: Boolean, xRestrict: Int, illustAiType: Int): Boolean =
        enabled && !covered && (restrictedLabel(xRestrict) != null || isAiGenerated(illustAiType))
}

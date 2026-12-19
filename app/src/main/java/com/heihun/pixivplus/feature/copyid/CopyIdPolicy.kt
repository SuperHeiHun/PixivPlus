package com.heihun.pixivplus.feature.copyid

/** 复制菜单只接受正整数作者 UID / 插画 ID / 小说 ID，并生成本地纯数字文本。 */
object CopyIdPolicy {
    fun validId(id: Long?): Long? = id?.takeIf { it > 0L }

    fun format(id: Long?): String? = validId(id)?.toString()

    /** 优先使用页面入口携带的目标 ID；缺失或非法时回退到已加载实体 ID。 */
    fun resolveId(target: Long?, loaded: Long?): Long? = validId(target) ?: validId(loaded)
}

package com.heihun.pixivplus.core.config

/** 配置损坏时恢复默认值；用户输入仅接受 1～100 行的整数。 */
internal object CaptionPreviewLines {
    const val DEFAULT = 5
    const val MAX = 100

    fun parse(raw: String): Int? = raw.trim().toIntOrNull()?.takeIf { it in 1..MAX }
    fun resolve(raw: String): Int = parse(raw) ?: DEFAULT
    fun normalize(raw: String): String = resolve(raw).toString()
}

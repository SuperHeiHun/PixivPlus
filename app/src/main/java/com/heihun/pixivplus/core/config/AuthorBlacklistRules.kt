package com.heihun.pixivplus.core.config

import com.heihun.pixivplus.core.net.FilterRules

internal object AuthorBlacklistRules {
    data class Entry(val rule: String, val authorId: Long?)
    fun entries(raw: String): List<Entry> = FilterRules.parse(raw).map { Entry(it, id(it)) }
    fun id(raw: String): Long? = raw.takeIf { it.isNotEmpty() && it.all { ch -> ch in '0'..'9' } }
        ?.toLongOrNull()?.takeIf { it > 0 }
    fun remove(raw: String, rule: String): String = serialize(FilterRules.parse(raw).filterNot { it == rule })
    private fun serialize(rules: List<String>) = rules.joinToString("\n") { rule ->
        if (rule.any { it in ",，、;；" } || (rule.startsWith('"') && rule.endsWith('"'))) "\"$rule\"" else rule
    }
}

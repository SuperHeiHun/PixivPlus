package com.heihun.pixivplus.feature.menuorder

internal object MenuOrderPolicy {
    fun parse(value: String): List<String> = value.split(',').asSequence().map { it.trim() }
        .filter { it.matches(Regex("[a-z][a-z0-9_]{0,79}")) }.distinct().take(100).toList()

    fun complete(configured: String, defaults: List<String>): List<String> =
        (parse(configured).filter { it in defaults } + defaults).distinct()

    fun moveTo(items: List<String>, key: String, destination: Int): List<String> {
        val index = items.indexOf(key)
        if (index < 0 || destination !in items.indices || index == destination) return items
        return items.toMutableList().apply { add(destination, removeAt(index)) }
    }

    /** Reorder eligible slots only; action buttons and their toolbar priority stay unchanged. */
    fun <T> reorder(items: List<T>, keys: (T) -> String, eligible: (T) -> Boolean, order: List<String>): List<T> {
        val ranks = order.withIndex().associate { it.value to it.index }
        val sorted = items.filter(eligible).sortedBy { ranks[keys(it)] ?: Int.MAX_VALUE }.iterator()
        return items.map { if (eligible(it)) sorted.next() else it }
    }
}

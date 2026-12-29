package com.heihun.pixivplus.core.imagetranslate

internal class MangaDialogue {
    private val inputs = mutableMapOf<Int, String>()
    private val pages = mutableMapOf<Int, String>()

    fun before(index: Int): String {
        inputs[index]?.let { return it }
        var context = ""
        var cursor = index - 1
        while (context.length < 600) {
            val page = pages[cursor--] ?: break
            context = append(page, context)
        }
        return context
    }

    fun completed(index: Int, previous: String, text: String) {
        inputs[index] = previous
        pages[index] = text.takeLast(600)
    }

    companion object {
        fun append(previous: String, text: String): String {
            val tail = listOf(previous, text).filter { it.isNotBlank() }.joinToString("\n").takeLast(600)
            return if (tail.firstOrNull()?.isLowSurrogate() == true) tail.drop(1) else tail
        }

        // Anchor each row to its first box so a tall bubble cannot chain adjacent rows together.
        fun order(boxes: List<VerticalText.Box>): List<Int> {
            val sorted = boxes.indices.sortedBy { boxes[it].t }
            val result = mutableListOf<Int>()
            var start = 0
            while (start < sorted.size) {
                val anchor = boxes[sorted[start]]
                var end = start + 1
                while (end < sorted.size) {
                    val box = boxes[sorted[end]]
                    if ((box.t - anchor.t) * 2 > minOf(anchor.h, box.h)) break
                    end++
                }
                result.addAll(sorted.subList(start, end).sortedByDescending { boxes[it].r })
                start = end
            }
            return result
        }
    }
}

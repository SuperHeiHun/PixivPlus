package com.heihun.pixivplus.core.imagetranslate

internal object BubbleLayout {
    const val VERSION = "typeset-v3"
    /** Each axis owns its padding, so tall narrow crops still have breathing room at both ends. */
    fun padding(length: Int) = (length * .08f).toInt().coerceIn(2, 24)
    fun automaticVertical(text: String, preferred: Boolean): Boolean {
        if (!preferred || '\n' in text.trim()) return false
        val points = text.codePoints().toArray()
        val cjk = points.count { it in 0x3040..0x30ff || it in 0x3400..0x9fff || it in 0x20000..0x3134f }
        val latin = points.count { it in 'a'.code..'z'.code || it in 'A'.code..'Z'.code }
        return cjk > 0 && latin <= cjk
    }

    fun cornerPunctuation(cp: Int) = cp in intArrayOf('。'.code, '、'.code, '，'.code, '．'.code)
    private const val CLOSING = "。、，！？：；…)）】」』!?.,:;》〉〕”’]％%"
    private const val OPENING = "（(【「『《〈〔“‘["

    private fun penalty(g: IntArray, end: Int): Int {
        if (end == g.size) return 0
        val prev = g[end - 1].toChar(); val next = g[end].toChar()
        return when {
            next in CLOSING || prev in OPENING || prev == '—' && next == '—' -> 1000
            prev.isDigit() && next.isDigit() -> 200
            prev in CLOSING || next in OPENING -> 0
            else -> 3
        }
    }

    fun awkward(g: IntArray, sizes: IntArray): Int {
        var end = 0
        return sizes.count { end += it; penalty(g, end) >= 200 }
    }

    fun verticalGlyph(cp: Int): String = when (cp) {
        '（'.code, '('.code -> "︵"; '）'.code, ')'.code -> "︶"
        '「'.code, '“'.code -> "﹁"; '」'.code, '”'.code -> "﹂"
        '『'.code -> "﹃"; '』'.code -> "﹄"; '…'.code -> "︙"; '—'.code -> "︱"
        '《'.code -> "︽"; '》'.code -> "︾"; '【'.code -> "︻"; '】'.code -> "︼"
        else -> String(Character.toChars(cp))
    }

    fun fit(glyphs: IntArray, height: Int, largest: Int, minimum: Int, width: Int = Int.MAX_VALUE): Pair<Int, IntArray> {
        require(height > 0 && largest > 0 && width > 0)
        var step = largest
        var rows = height / step
        var sizes = columns(glyphs, rows)
        var breaks = awkward(glyphs, sizes)
        while (breaks > 0) {
            val candidate = height / (rows + 1)
            if (candidate <= 0 || candidate * 10 < largest * 9 || candidate * .9f < minimum) break
            rows = height / candidate
            val alternative = columns(glyphs, rows)
            val score = awkward(glyphs, alternative)
            if (score < breaks && alternative.size.toLong() * candidate <= width) {
                step = candidate
                sizes = alternative
                breaks = score
            }
        }
        return step to sizes
    }

    /** Balance vertical columns and avoid breaking before punctuation or after opening quotes. */
    fun columns(glyphs: IntArray, rows: Int): IntArray {
        require(rows > 0)
        val count = (glyphs.size + rows - 1) / rows
        if (count == 0) return intArrayOf()
        if (count == 1) return intArrayOf(glyphs.size)
        // Distribute unused cells globally. A local break can otherwise force a closing mark
        // to the top of the next-but-one column.
        val slack = count * rows - glyphs.size
        val choices = Array(count) { IntArray(slack + 1) }
        var costs = IntArray(slack + 1) { if (it == 0) 0 else Int.MAX_VALUE }
        for (col in 1..count) {
            val next = IntArray(slack + 1) { Int.MAX_VALUE }
            for (used in (if (col == count) slack else 0)..slack) {
                val end = col * rows - used
                val boundary = penalty(glyphs, end)
                for (before in 0..used) {
                    if (costs[before] == Int.MAX_VALUE) continue
                    val skipped = used - before
                    val cost = costs[before] + skipped * skipped + boundary
                    if (cost < next[used]) {
                        next[used] = cost
                        choices[col - 1][used] = skipped
                    }
                }
            }
            costs = next
        }
        var left = slack
        val sizes = IntArray(count)
        for (col in sizes.indices.reversed()) {
            val skipped = choices[col][left]
            sizes[col] = rows - skipped
            left -= skipped
        }
        return sizes
    }
}

package com.heihun.pixivplus.core.imagetranslate

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import com.heihun.pixivplus.core.translate.OpenAiTranslationPolicy
import com.heihun.pixivplus.core.translate.OpenAiTranslationPolicy.Format

class MangaTextTest {
    @Test fun acceptsFencesAndExplicitWrappedIds() {
        val rows = """[{"id":"1","translation":"乙"},{"id":0,"text":"甲"}]"""
        for (key in listOf("page", "translations", "results", "items", "data")) {
            val raw = "\uFEFF<think>planning</think>\n```JSON\n{\"$key\":$rows}\n```"
            assertEquals(listOf("甲", "乙"), MangaText.parse(raw, 2))
        }
        assertEquals(listOf("甲"), MangaText.parse("""{"id":"0","text":"甲"}""", 1))
    }

    @Test fun rejectsAmbiguousOrUnnumberedReplies() {
        val a = """[{"id":0,"text":"甲"}]"""
        for (raw in listOf("$a$a", "[\"甲\"]", "{\"page\":$a,\"items\":$a}", a.replace(":0", ":1"),
            a.replace(":0", ":0.1"), a.replace(":0", ":\"00\""), a.replace("甲", " "), a.replace("甲", "字".repeat(2049)))) {
            assertNull(MangaText.parse(raw, 1))
        }
    }

    @Test fun retriesBrokenPageWithIndependentLocalIds() {
        val calls = mutableListOf<Int>()
        val result = MangaText.openAi(listOf("a", "b", "c"), "prev") { payload, format ->
            assertEquals(if (calls.isEmpty()) Format.PAGE_JSON else Format.PAGE_LINES, format)
            val input = JSONObject(payload)
            assertEquals(if (calls.size == 2) "prev\n甲\n乙" else "prev", input.getString("previous"))
            val page = input.getJSONArray("page")
            calls.add(page.length())
            assertEquals(0, page.getJSONObject(0).getInt("id"))
            when (calls.size) {
                1 -> "[{"
                2 -> """[{"id":1,"text":"乙"},{"id":0,"text":"甲"}]"""
                else -> """[{"id":0,"text":"丙"}]"""
            }
        }
        assertEquals(listOf(3, 2, 1), calls)
        assertEquals(listOf("甲", "乙", "丙"), result)
    }

    @Test fun onlyValidatedQuartersEnterFollowingContext() {
        val contexts = mutableListOf<String>()
        val result = MangaText.openAi(listOf("a", "b", "c", "d"), "前") { payload, _ ->
            contexts.add(JSONObject(payload).getString("previous"))
            when (contexts.size) {
                3 -> "#0: 甲"
                4 -> "#0: 乙"
                6 -> "#0: 丙"
                7 -> "#0: 丁"
                else -> "#0: 无效"
            }
        }
        assertEquals(listOf("甲", "乙", "丙", "丁"), result)
        assertEquals(listOf("前", "前", "前", "前\n甲", "前\n甲\n乙", "前\n甲\n乙", "前\n甲\n乙\n丙"), contexts)
    }

    @Test fun noRetryOnHttpOrCancellation() {
        for (e in listOf(ImageIssue(ImageIssue.Kind.HTTP, 429), java.util.concurrent.CancellationException())) {
            var calls = 0
            val error = runCatching { MangaText.openAi(listOf("a", "b"), "") { _, _ -> calls++; throw e } }.exceptionOrNull()
            assertSame(e, error)
            assertEquals(1, calls)
        }
    }

    @Test fun boundedFailureHasNoResponseText() {
        var calls = 0
        val error = runCatching { MangaText.openAi(List(8) { "original" }, "") { _, _ ->
            calls++; """[{"id":0,"text":"PRIVATE"},{"id":0,"text":"PRIVATE"}]"""
        } }.exceptionOrNull() as ImageIssue
        assertEquals(3, calls)
        assertEquals(ImageIssue.Mapping.DUPLICATE_ID, error.mapping)
        assertFalse(ImageDiagnostics.technical(error).contains("PRIVATE"))
    }

    @Test fun malformedJsonUsesNumberedFallbackWithoutEscapingDialogue() {
        val formats = mutableListOf<Format>()
        val result = MangaText.openAi(listOf("a", "b", "c"), "") { _, format ->
            formats.add(format)
            when (formats.size) {
                1 -> """[{"id":0,"text":"truncated"""
                2 -> "```text\r\n#1: 他说\"你好\"！\r\n＃0：甲：乙\\丙\r\n```"
                else -> "<think>thinking</think>\n#0: ？！"
            }
        }
        assertEquals(listOf(Format.PAGE_JSON, Format.PAGE_LINES, Format.PAGE_LINES), formats)
        assertEquals(listOf("甲：乙\\丙", "他说\"你好\"！", "？！"), result)
    }

    @Test fun numberedFallbackRejectsMissingDuplicatedAndUnlabelledText() {
        for (bad in listOf("#0: 甲", "#0: 甲\n#0: 乙", "#0: 甲\n#2: 乙", "#0: 甲\n乙",
            "#0: 甲\n#1:", "#0: 甲\n#1: 乙\nextra", "#0: 甲\n#1: " + "乙".repeat(2049))) {
            assertNull(MangaText.parse(bad, 2))
        }
    }

    @Test fun retryFailurePropagatesWithoutAnotherRequest() {
        var calls = 0
        val error = runCatching { MangaText.openAi(listOf("a"), "") { _, _ ->
            calls++
            if (calls == 1) "[{" else throw ImageIssue(ImageIssue.Kind.HTTP, 429)
        } }.exceptionOrNull() as ImageIssue
        assertEquals(429, error.number)
        assertEquals(2, calls)
    }

    @Test fun retryPromptChangesOnlyForMangaFallback() {
        val payload = MangaText.request(List(14) { "test" }, "prev")
        fun prompt(format: Format) = JSONObject(OpenAiTranslationPolicy.requestBody("test", "zh-CN", payload, format))
            .getJSONArray("messages").getJSONObject(0).getString("content")
        assertTrue(prompt(Format.PAGE_LINES).contains("#0:"))
        assertTrue(prompt(Format.PAGE_LINES).contains("exactly 14 lines"))
        assertTrue(prompt(Format.PAGE_LINES).contains("#13:"))
        assertTrue(prompt(Format.PAGE_JSON).contains("JSON array"))
        assertFalse(prompt(Format.TEXT).contains("#0:"))
    }

    @Test fun identicalFifteenthLineNeedsNoExtraRequest() {
        var calls = 0
        val expected = List(28) { "译$it" }
        val actual = MangaText.openAi(expected, "") { _, _ ->
            calls++
            if (calls == 1) "[{" else {
                val rows = List(14) { "#$it: 译${(calls - 2) * 14 + it}" }
                (rows + rows.last()).joinToString("\n")
            }
        }
        assertEquals(expected, actual)
        assertEquals(3, calls)
    }

    @Test fun extraFifteenthLineSplitsOnlyFailedGroupAndKeepsOrder() {
        for (bad in listOf(setOf(0), setOf(14), setOf(0, 14))) {
            val sizes = mutableListOf<Int>()
            val actual = MangaText.openAi(List(28) { "$it" }, "prev") { payload, format ->
                val page = JSONObject(payload).getJSONArray("page")
                sizes.add(page.length())
                val start = page.getJSONObject(0).getString("text").toInt()
                val valid = (0 until page.length()).reversed().joinToString("\n") { "#$it: 译${start + it}" }
                when {
                    format == Format.PAGE_JSON -> "[{"
                    page.length() == 14 && start in bad -> "$valid\n#14: 多余"
                    else -> valid
                }
            }
            assertEquals(List(28) { "译$it" }, actual)
            assertEquals(3 + bad.size * 2, sizes.size)
            assertEquals(2, sizes.count { it == 14 })
        }
    }

    @Test fun conflictingDuplicateCannotBeSilentlyDropped() {
        var calls = 0
        val error = runCatching { MangaText.openAi(listOf("a"), "") { _, _ ->
            calls++; "#0: 甲\n#0: 乙"
        } }.exceptionOrNull() as ImageIssue
        assertEquals(ImageIssue.Mapping.WRONG_COUNT, error.mapping)
        assertEquals(2, calls)
    }

    @Test fun transportFailureDuringQuarterStopsImmediately() {
        for (failure in listOf(ImageIssue(ImageIssue.Kind.NETWORK), java.util.concurrent.CancellationException())) {
            var calls = 0
            val error = runCatching { MangaText.openAi(List(28) { "a" }, "") { _, _ ->
                if (++calls == 3) throw failure
                "#0: 甲"
            } }.exceptionOrNull()
            assertSame(failure, error)
            assertEquals(3, calls)
        }
    }

    @Test fun strictPageMapping() {
        val a = """{"id":0,"text":"甲"}"""
        val b = """{"id":1,"text":"乙"}"""
        assertEquals(listOf("甲", "乙"), MangaText.parse("[$b,$a]", 2))
        for (bad in listOf("[$b]", "[$a,$a]", "[$a,$b,$b]", "[$a,{}]", "[$a,${b.replace('1','2')}]", "null")) {
            assertNull(MangaText.parse(bad, 2))
        }
    }

    @Test fun onlyInkAndAntialiasPixelsArePainted() {
        for (background in listOf(-1, -16777216, 0xffedf8aa.toInt())) {
            val pixels = IntArray(400) { background }
            for (i in 4..14) pixels[20 * i + 10] = background xor 0xffffff
            val patch = BubbleMask.repair(pixels, 20, 20)!!
            assertEquals(background, patch.pixels[210])
            assertEquals(0, patch.pixels[205])
            assertEquals(background == -16777216, patch.dark)
        }
    }

    @Test fun busyBackgroundIsNotErased() {
        assertNull(BubbleMask.repair(IntArray(400) { if (it % 2 == 0) -1 else -16777216 }, 20, 20))
    }
}

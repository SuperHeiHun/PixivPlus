package com.heihun.pixivplus.core.imagetranslate

import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.config.ConfigStore
import com.heihun.pixivplus.core.i18n.WorkText as W
import com.heihun.pixivplus.core.imagetranslate.ImageIssue.Mapping
import com.heihun.pixivplus.core.net.ProxyHttp
import com.heihun.pixivplus.core.task.TaskExecution
import com.heihun.pixivplus.core.translate.OpenAiTranslationPolicy.Format
import com.heihun.pixivplus.core.translate.TranslationProvider
import com.heihun.pixivplus.core.translate.Translator
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URL
import java.net.URLEncoder

internal object MangaText {
    fun request(lines: List<String>, previous: String): String {
        val items = JSONArray()
        lines.forEachIndexed { i, text -> items.put(JSONObject().put("id", i).put("text", text)) }
        return JSONObject().put("previous", previous.takeLast(600)).put("page", items).toString()
    }

    fun parse(raw: String, count: Int): List<String>? = try { decode(raw, count) } catch (_: ImageIssue) { null }

    private val numbered = Regex("""[#＃]([0-9]+)\s*[:：]\s*(.*)""")

    private fun decode(raw: String, count: Int, retry: Boolean = false): List<String> {
        var body = raw.trim().removePrefix("\uFEFF").trimStart()
        if (body.startsWith("<think>") && "</think>" in body) body = body.substringAfter("</think>").trim()
        if (body.startsWith("```") && body.endsWith("```") && body.length >= 6) {
            body = body.drop(3).dropLast(3).trim()
            if (body.lineSequence().first().trim().lowercase() in setOf("json", "text", "plaintext", "txt")) {
                body = body.substringAfter('\n', "").trimStart()
            } else if (body.startsWith("json", ignoreCase = true)) body = body.drop(4).trimStart()
        }
        if (body.startsWith('#') || body.startsWith('＃')) {
            val rows = JSONArray()
            val seen = mutableSetOf<String>()
            for (line in body.lineSequence().filterNot { it.isBlank() }) {
                val row = line.trim()
                // Only an exact repeated line is redundant. Never discard conflicting translations.
                if (retry && !seen.add(row)) continue
                val match = numbered.matchEntire(row)
                    ?: throw ImageIssue(ImageIssue.Kind.RESPONSE, rows.length(), Mapping.INVALID_LINE)
                rows.put(JSONObject().put("id", match.groupValues[1]).put("text", match.groupValues[2]))
                if (rows.length() > count) throw ImageIssue(ImageIssue.Kind.TEXT, rows.length(), Mapping.WRONG_COUNT)
            }
            return ordered(rows, count)
        }
        if (retry && !body.startsWith('[') && !body.startsWith('{')) {
            throw ImageIssue(ImageIssue.Kind.RESPONSE, mapping = Mapping.INVALID_LINE)
        }
        val root = try {
            val reader = JSONTokener(body)
            reader.nextValue().also {
                if (reader.nextClean() != '\u0000') throw ImageIssue(ImageIssue.Kind.RESPONSE, mapping = Mapping.INVALID_JSON)
            }
        } catch (_: org.json.JSONException) {
            throw ImageIssue(ImageIssue.Kind.RESPONSE, mapping = Mapping.INVALID_JSON)
        }
        val items = when (root) {
            is JSONArray -> root
            is JSONObject -> if (count == 1 && root.has("id")) JSONArray().put(root) else
                listOf("page", "translations", "items", "results", "data").mapNotNull { root.optJSONArray(it) }.singleOrNull()
            else -> null
        } ?: throw ImageIssue(ImageIssue.Kind.RESPONSE, mapping = Mapping.INVALID_SHAPE)
        return ordered(items, count)
    }

    private fun ordered(items: JSONArray, count: Int): List<String> {
        if (items.length() != count) throw ImageIssue(ImageIssue.Kind.TEXT, items.length(), Mapping.WRONG_COUNT)
        val output = arrayOfNulls<String>(count)
        repeat(count) { i ->
            val item = items.optJSONObject(i) ?: throw ImageIssue(ImageIssue.Kind.RESPONSE, i, Mapping.INVALID_SHAPE)
            val id = when (val value = item.opt("id")) {
                is Int -> value
                is String -> value.toIntOrNull()?.takeIf { it.toString() == value }
                else -> null
            }
            if (id == null || id !in output.indices) throw ImageIssue(ImageIssue.Kind.IDS, i, Mapping.INVALID_ID)
            if (output[id] != null) throw ImageIssue(ImageIssue.Kind.IDS, id, Mapping.DUPLICATE_ID)
            val text = ((if (item.has("text")) item.opt("text") else item.opt("translation")) as? String)?.trim()
            if (text.isNullOrEmpty()) throw ImageIssue(ImageIssue.Kind.TEXT, id, Mapping.EMPTY_TEXT)
            if (text.length > 2048) throw ImageIssue(ImageIssue.Kind.TEXT, id, Mapping.TOO_LONG)
            output[id] = text
        }
        return output.map { requireNotNull(it) }
    }

    /** Retry only malformed assistant content, never transport/auth failures. Each batch owns its ID space. */
    fun openAi(lines: List<String>, previous: String, send: (String, Format) -> String): List<String> {
        if (lines.isEmpty()) return emptyList()
        val raw = send(request(lines, previous), Format.PAGE_JSON)
        try { return decode(raw, lines.size) } catch (_: ImageIssue) {
            // One page, at most two halves and four quarters. Keep successful siblings intact.
            var context = previous
            fun retry(part: List<String>, canSplit: Boolean): List<String> {
                TaskExecution.check()
                val reply = send(request(part, context), Format.PAGE_LINES)
                TaskExecution.check()
                return try {
                    decode(reply, part.size, retry = true).also {
                        context = MangaDialogue.append(context, it.joinToString("\n"))
                    }
                } catch (error: ImageIssue) {
                    if (!canSplit || part.size == 1) throw error
                    part.chunked((part.size + 1) / 2).flatMap { retry(it, false) }
                }
            }
            return lines.chunked((lines.size + 1) / 2).flatMap { retry(it, true) }
        }
    }

    fun batch(lines: List<String>, send: (List<String>) -> String): List<String> {
        val translations = mutableMapOf<String, String>()
        for (chunk in lines.distinct().chunked(24)) {
            val raw = send(chunk)
            val result = runCatching {
                val items = JSONArray(raw)
                require(items.length() == chunk.size)
                List(chunk.size) { i -> (items.get(i) as String).trim().also { require(it.length in 1..2048) } }
            }.getOrNull() ?: throw ImageIssue(ImageIssue.Kind.RESPONSE)
            translations.putAll(chunk.zip(result))
        }
        return lines.map { translations.getValue(it) }
    }

    private fun google(store: ConfigStore, lines: List<String>): List<String> {
        val target = Translator.targetOf(store).code
        val endpoint = URL("https://translate.googleapis.com/translate_a/t?client=gtx&sl=ja&tl=$target")
        var done = 0
        val total = lines.distinct().size
        return batch(lines) { chunk ->
            TaskExecution.check()
            val body = chunk.joinToString("&") { "q=" + URLEncoder.encode(it, "UTF-8") }
            val response = ProxyHttp.request(store, endpoint, "POST",
                mapOf("Content-Type" to "application/x-www-form-urlencoded; charset=UTF-8"),
                body.toByteArray(), maxBodyChars = 256 * 1024, readTimeoutMs = 20000, followRedirects = false)
            TaskExecution.check()
            if (response == null) throw ImageIssue(ImageIssue.Kind.NETWORK)
            if (response.code != 200) throw ImageIssue(ImageIssue.Kind.HTTP, response.code)
            done += chunk.size
            TaskExecution.progress(W.TRANSLATING(), done, total)
            response.body
        }
    }

    fun translate(store: ConfigStore, regions: List<Region>, previous: String = "", narPage: Boolean = false,
                  refresh: Boolean = false): List<Region> {
        if (regions.isEmpty()) return emptyList()
        val lines = if (store.get(ConfigKeys.TRANSLATE_PROVIDER) == TranslationProvider.OPENAI_CHAT) {
            openAi(regions.map { it.text }, previous) { payload, format ->
                Translator.requestOpenAiPage(store, payload, format) ?: failed(Translator.lastError)
            }
        } else if (narPage) google(store, regions.map { it.text }) else regions.mapIndexed { i, region ->
            TaskExecution.progress(W.TRANSLATING(), i + 1, regions.size)
            val result = Translator.translate(store, region.text, refresh = refresh)
            result.text?.takeIf { it.isNotBlank() } ?: failed(result.error)
        }
        return regions.mapIndexed { i, region -> region.copy(text = lines[i]) }
    }

    private fun failed(reason: String?): Nothing {
        val code = Regex("""\bHTTP (\d{3})\b""").find(reason.orEmpty())?.groupValues?.get(1)?.toInt()
        if (code != null) throw ImageIssue(ImageIssue.Kind.HTTP, code)
        throw ImageIssue(when (reason) {
            W.TRANSLATION_AI_KEY_REQUIRED(), W.TRANSLATION_AI_BASE_URL_INVALID() -> ImageIssue.Kind.CONFIG
            W.TRANSLATION_PARSE_FAILED() -> ImageIssue.Kind.RESPONSE
            else -> ImageIssue.Kind.NETWORK
        })
    }
}

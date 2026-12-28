package com.heihun.pixivplus.core.imagetranslate

import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.config.ConfigStore
import com.heihun.pixivplus.core.i18n.WorkText as W
import com.heihun.pixivplus.core.net.ProxyHttp
import com.heihun.pixivplus.core.task.TaskExecution
import com.heihun.pixivplus.core.translate.TranslationProvider
import com.heihun.pixivplus.core.translate.Translator
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder

internal object MangaText {
    fun request(lines: List<String>, previous: String): String {
        val items = JSONArray()
        lines.forEachIndexed { i, text -> items.put(JSONObject().put("id", i).put("text", text)) }
        return JSONObject().put("previous", previous.takeLast(600)).put("page", items).toString()
    }

    fun parse(raw: String, count: Int): List<String>? = runCatching {
        val items = JSONArray(raw.trim().removePrefix("```json").removeSuffix("```").trim())
        require(items.length() == count)
        val output = arrayOfNulls<String>(count)
        repeat(count) { i ->
            val item = items.getJSONObject(i)
            val id = item.get("id") as Int
            val text = (item.get("text") as String).trim()
            require(id in output.indices && output[id] == null && text.length in 1..2048)
            output[id] = text
        }
        output.map { requireNotNull(it) }
    }.getOrNull()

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

    fun translate(store: ConfigStore, regions: List<Region>, previous: String = "", narPage: Boolean = false): List<Region> {
        if (regions.isEmpty()) return emptyList()
        val lines = if (store.get(ConfigKeys.TRANSLATE_PROVIDER) == TranslationProvider.OPENAI_CHAT) {
            val response = Translator.requestOpenAiPage(store, request(regions.map { it.text }, previous))
            if (response == null) failed(Translator.lastError)
            parse(response, regions.size) ?: throw ImageIssue(ImageIssue.Kind.TEXT)
        } else if (narPage) google(store, regions.map { it.text }) else regions.mapIndexed { i, region ->
            TaskExecution.progress(W.TRANSLATING(), i + 1, regions.size)
            val result = Translator.translate(store, region.text)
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

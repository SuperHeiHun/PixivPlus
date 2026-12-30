package com.heihun.pixivplus.core.translate

import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.config.ConfigStore
import com.heihun.pixivplus.core.i18n.SettingsText as S
import com.heihun.pixivplus.core.i18n.WorkText as W
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.net.ProxyHttp
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * 简介 / 小说翻译。
 *
 * 使用 Google 翻译免费端点（无需密钥），请求沿用模块代理设置；
 * 长文本按段落 / 句子切块串行翻译，结果带内存缓存。
 */
object Translator {

    private const val TAG = "Translator"
    private const val ENDPOINT =
        "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&dt=t"

    /** 单次请求的最大文本长度；调用方可据此自行分块。 */
    const val MAX_CHUNK_CHARS = 3500
    private const val MAX_CACHE_ENTRIES = 400
    private const val MODULE_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    data class Target(val code: String, val label: String)

    data class Result(val text: String?, val error: String?)

    val TARGETS get() = listOf(
        Target("zh-CN", S.TARGET_ZH_CN()),
        Target("zh-TW", S.TARGET_ZH_TW()),
        Target("en", S.TARGET_EN()),
        Target("ja", S.TARGET_JA()),
        Target("ko", S.TARGET_KO()),
        Target("fr", "Français"),
        Target("de", "Deutsch"),
        Target("es", "Español"),
        Target("pt", "Português"),
        Target("it", "Italiano"),
        Target("ru", "Русский"),
        Target("uk", "Українська"),
        Target("pl", "Polski"),
        Target("nl", "Nederlands"),
        Target("tr", "Türkçe"),
        Target("ar", "العربية"),
        Target("hi", "हिन्दी"),
        Target("th", "ไทย"),
        Target("vi", "Tiếng Việt"),
        Target("id", "Bahasa Indonesia"),
        Target("ms", "Bahasa Melayu")
    )

    private val cache = ConcurrentHashMap<String, String>()
    fun clearCache() { cache.clear() }

    fun targetOf(store: ConfigStore): Target {
        val configured = store.get(ConfigKeys.TRANSLATE_TARGET)
        if (!supportsCustomTarget) return TARGETS.firstOrNull { it.code == configured } ?: TARGETS[0]
        val code = normalizeTargetCode(configured)
        return TARGETS.firstOrNull { it.code.equals(code, ignoreCase = true) }
            ?: if (code != null) Target(code, code) else TARGETS[0]
    }

    val supportsCustomTarget: Boolean
        get() = com.heihun.pixivplus.core.Host.versionName == "6.208.0" &&
            com.heihun.pixivplus.core.Host.versionCode == 71335L

    fun normalizeTargetCode(value: String): String? {
        val code = value.trim().replace('_', '-')
        if (code.length !in 2..63 || !code.matches(Regex("[A-Za-z]{2,8}(-[A-Za-z0-9]{1,8})*"))) return null
        return TARGETS.firstOrNull { it.code.equals(code, ignoreCase = true) }?.code ?: code
    }

    /** 最近一次翻译失败的详细原因（模块栈 + 宿主栈），供 UI 展示。 */
    private val errorsByThread = ThreadLocal<String>()
    var lastError: String?
        get() = errorsByThread.get()
        private set(value) { if (value == null) errorsByThread.remove() else errorsByThread.set(value) }

    fun translate(
        store: ConfigStore,
        text: String,
        refresh: Boolean = false,
        onProgress: ((done: Int, total: Int) -> Unit)? = null
    ): Result {
        if (text.isBlank()) return Result("", null)
        val chunks = splitChunks(text)
        if (chunks.isEmpty()) return Result("", null)
        val builder = StringBuilder()
        for ((index, chunk) in chunks.withIndex()) {
            onProgress?.invoke(index, chunks.size)
            val result = translateChunk(store, chunk, refresh)
            if (result.text == null) {
                return Result(null, result.error ?: lastError ?: W.TRANSLATION_REQUEST_FAILED())
            }
            if (builder.isNotEmpty()) builder.append('\n')
            builder.append(result.text)
        }
        return Result(builder.toString(), null)
    }

    /**
     * 翻译单块文本（不做切分，调用方自行保证不超过 [MAX_CHUNK_CHARS]），结果带内存缓存。
     * 供小说翻译等需要按结构行自行分块的调用方使用。
     */
    fun translateChunk(store: ConfigStore, text: String, refresh: Boolean = false): Result {
        com.heihun.pixivplus.core.task.TaskExecution.check()
        if (text.isBlank()) return Result("", null)
        val target = targetOf(store)
        val provider = TranslationProvider.normalize(store.get(ConfigKeys.TRANSLATE_PROVIDER))
        val providerKey = if (provider == TranslationProvider.OPENAI_CHAT) {
            "${store.get(ConfigKeys.TRANSLATE_AI_BASE_URL)}:${store.get(ConfigKeys.TRANSLATE_AI_MODEL)}"
        } else provider
        val key = cacheKey(providerKey, target.code, text)
        if (!refresh) cache[key]?.let { return Result(it, null) }
        lastError = null
        val translated = if (provider == TranslationProvider.OPENAI_CHAT) {
            requestOpenAiChunk(store, target.code, text)
        } else {
            requestChunk(store, target.code, text)
        }
        com.heihun.pixivplus.core.task.TaskExecution.check()
        return if (translated == null) {
            Result(null, lastError ?: W.TRANSLATION_REQUEST_FAILED())
        } else {
            if (cache.size > MAX_CACHE_ENTRIES) cache.clear()
            cache[key] = translated
            Result(translated, null)
        }
    }

    private fun requestChunk(store: ConfigStore, target: String, chunk: String): String? {
        val body = "q=" + URLEncoder.encode(chunk, "UTF-8")
        val errors = ArrayList<String>()

        // 1) 模块网络栈（含 SOCKS 认证等自建能力）。
        try {
            val response = ProxyHttp.request(
                store = store,
                url = URL("$ENDPOINT&tl=$target"),
                method = "POST",
                headers = mapOf("Content-Type" to "application/x-www-form-urlencoded; charset=UTF-8"),
                body = body.toByteArray(Charsets.UTF_8),
                maxBodyChars = 2 * 1024 * 1024,
                connectTimeoutMs = 8000,
                readTimeoutMs = 20000
            )
            if (response != null && response.code == 200) {
                parseResponse(response.body)?.let { return it }
                errors += W.TRANSLATION_PARSE_FAILED()
                ModuleLog.w(TAG, "module translate parse failed")
            } else {
                val reason = response?.let { "HTTP ${it.code}" }
                    ?: (ProxyHttp.lastFailureReason() ?: W.TRANSLATION_REQUEST_FAILED())
                errors += W.MODULE_NETWORK_REASON(reason)
                ModuleLog.w(TAG, "module translate failed: $reason")
            }
        } catch (t: Throwable) {
            com.heihun.pixivplus.core.task.TaskExecution.check()
            errors += W.MODULE_NETWORK_REASON(t.message ?: t.javaClass.simpleName)
            ModuleLog.w(TAG, "module translate exception: ${t.javaClass.simpleName}: ${t.message}")
        }

        // 2) 宿主网络栈（自动使用系统代理 / App 代理选择器）。
        com.heihun.pixivplus.core.task.TaskExecution.check()
        requestChunkHost(target, body)?.let { return it }

        lastError = W.TRANSLATION_PROXY_HELP((errors + W.HOST_NETWORK_FAILED()).joinToString(" · "))
        return null
    }

    /** OpenAI Chat Completions-compatible request. AI errors are surfaced without Google fallback. */
    internal fun requestOpenAiPage(store: ConfigStore, page: String, format: OpenAiTranslationPolicy.Format): String? =
        requestOpenAiChunk(store, targetOf(store).code, page, format)

    private fun requestOpenAiChunk(store: ConfigStore, target: String, chunk: String,
                                   format: OpenAiTranslationPolicy.Format = OpenAiTranslationPolicy.Format.TEXT): String? {
        val baseUrl = store.get(ConfigKeys.TRANSLATE_AI_BASE_URL)
        val model = TranslationProvider.normalizeModel(store.get(ConfigKeys.TRANSLATE_AI_MODEL))
        val apiKey = TranslationProvider.normalizeApiKey(store.get(ConfigKeys.TRANSLATE_AI_API_KEY))
        if (apiKey.isBlank()) {
            lastError = W.TRANSLATION_AI_KEY_REQUIRED()
            return null
        }
        if (OpenAiTranslationPolicy.normalizeBaseUrl(baseUrl).isBlank()) {
            lastError = W.TRANSLATION_AI_BASE_URL_INVALID()
            return null
        }
        com.heihun.pixivplus.core.task.TaskExecution.check()
        return try {
            val response = ProxyHttp.request(
                store = store,
                url = URL(OpenAiTranslationPolicy.endpoint(baseUrl)),
                method = "POST",
                headers = mapOf(
                    "Authorization" to "Bearer $apiKey",
                    "Accept" to "application/json",
                    "Content-Type" to "application/json; charset=UTF-8"
                ),
                body = OpenAiTranslationPolicy.requestBody(model, target, chunk, format).toByteArray(Charsets.UTF_8),
                maxBodyChars = 2 * 1024 * 1024,
                connectTimeoutMs = 10000,
                readTimeoutMs = 60000
            )
            com.heihun.pixivplus.core.task.TaskExecution.check()
            if (response == null) {
                val reason = ProxyHttp.lastFailureReason() ?: W.TRANSLATION_REQUEST_FAILED()
                lastError = W.TRANSLATION_AI_FAILED(reason.take(240))
                ModuleLog.w(TAG, "OpenAI-compatible translation request failed: $reason")
                return null
            }
            if (response.code !in 200..299) {
                val reason = OpenAiTranslationPolicy.errorMessage(response.body) ?: "HTTP ${response.code}"
                lastError = W.TRANSLATION_AI_FAILED("HTTP ${response.code}: ${reason.take(200)}")
                ModuleLog.w(TAG, "OpenAI-compatible translation returned HTTP ${response.code}")
                return null
            }
            OpenAiTranslationPolicy.parseResponse(response.body) ?: run {
                lastError = W.TRANSLATION_PARSE_FAILED()
                ModuleLog.w(TAG, "OpenAI-compatible translation response could not be parsed")
                null
            }
        } catch (t: Throwable) {
            com.heihun.pixivplus.core.task.TaskExecution.check()
            lastError = W.TRANSLATION_AI_FAILED(t.javaClass.simpleName)
            ModuleLog.w(TAG, "OpenAI-compatible translation failed (${t.javaClass.simpleName})")
            null
        }
    }

    private fun requestChunkHost(target: String, formBody: String): String? {
        var connection: HttpURLConnection? = null
        var cancellation: java.io.Closeable? = null
        return try {
            connection = URL("$ENDPOINT&tl=$target").openConnection() as HttpURLConnection
            val activeConnection = connection
            cancellation = java.io.Closeable { activeConnection.disconnect() }
            com.heihun.pixivplus.core.task.TaskExecution.register(cancellation)
            connection.requestMethod = "POST"
            connection.connectTimeout = 8000
            connection.readTimeout = 20000
            connection.doOutput = true
            connection.setRequestProperty(
                "Content-Type",
                "application/x-www-form-urlencoded; charset=UTF-8"
            )
            connection.setRequestProperty("User-Agent", MODULE_UA)
            connection.outputStream.use { output ->
                output.write(formBody.toByteArray(Charsets.UTF_8))
                output.flush()
            }
            if (connection.responseCode !in 200..299) {
                ModuleLog.w(TAG, "host translate http ${connection.responseCode}")
                return null
            }
            val text = connection.inputStream.use { input ->
                input.readBytes().toString(Charsets.UTF_8)
            }
            parseResponse(text) ?: run {
                ModuleLog.w(TAG, "host translate parse failed")
                null
            }
        } catch (t: Throwable) {
            com.heihun.pixivplus.core.task.TaskExecution.check()
            ModuleLog.w(TAG, "host translate failed: ${t.javaClass.simpleName}: ${t.message}")
            null
        } finally {
            cancellation?.let { com.heihun.pixivplus.core.task.TaskExecution.unregister(it) }
            try {
                connection?.disconnect()
            } catch (_: Throwable) {
            }
        }
    }

    /** 解析 `[[[译文, 原文, ...], ...], ...]` 结构，拼接全部片段。 */
    fun parseResponse(json: String): String? {
        return try {
            val root = JSONArray(json)
            val segments = root.optJSONArray(0) ?: return null
            val builder = StringBuilder()
            for (index in 0 until segments.length()) {
                val segment = segments.optJSONArray(index) ?: continue
                if (segment.isNull(0)) continue
                builder.append(segment.optString(0, ""))
            }
            builder.toString()
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * 按段落切块；单段超长时优先在句末标点切分，其次硬切。
     * 返回的块之间用换行拼接，保证译文段落结构。
     */
    fun splitChunks(text: String, maxChars: Int = MAX_CHUNK_CHARS): List<String> {
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        val result = ArrayList<String>()
        val current = StringBuilder()
        fun pushCurrent() {
            val value = current.toString().trim('\n')
            current.setLength(0)
            if (value.isNotEmpty()) result.add(value)
        }
        for (paragraph in normalized.split('\n')) {
            if (paragraph.length > maxChars) {
                pushCurrent()
                var rest = paragraph
                while (rest.length > maxChars) {
                    var cut = -1
                    for (mark in listOf('。', '！', '？', '!', '?', '.')) {
                        val index = rest.lastIndexOf(mark, maxChars - 1)
                        if (index > cut) cut = index
                    }
                    if (cut < maxChars / 2) cut = maxChars - 1
                    result.add(rest.substring(0, cut + 1))
                    rest = rest.substring(cut + 1)
                }
                if (rest.isNotEmpty()) current.append(rest)
                continue
            }
            if (current.isNotEmpty() && current.length + paragraph.length + 1 > maxChars) {
                pushCurrent()
            }
            if (current.isNotEmpty()) current.append('\n')
            current.append(paragraph)
        }
        pushCurrent()
        return result
    }

    private fun cacheKey(provider: String, target: String, text: String): String =
        "$provider:$target:${text.length}:${text.hashCode()}"
}

package com.heihun.pixivplus.core.net

import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.util.ReflectUtil
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import java.io.Reader
import java.io.StringReader
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

object ApiHooks {

    private const val RESPONSE_BODY_CLASS = "okhttp3.ResponseBody"
    private const val SERVER_INTERCEPTOR_CLASS = "okhttp3.internal.http.CallServerInterceptor"
    private const val SEARCH_PATH = "/v1/search"
    private const val TRACE_LIMIT = 40
    private const val SEARCH_CONTEXT_EXTRA = "pixivplus_search_context"

    private val installed = AtomicBoolean(false)
    private val charStreamCalls = java.util.concurrent.atomic.AtomicInteger(0)
    private val stringCalls = java.util.concurrent.atomic.AtomicInteger(0)
    private val authHeader = java.util.concurrent.atomic.AtomicReference<String?>(null)
    private val hostClientRef = java.util.concurrent.atomic.AtomicReference<Any?>(null)
    private val searchCalls = WeakHashMap<Any, SearchCallContext>()
    private val searchBodies = WeakHashMap<Any, SearchCallContext>()
    private val authorProfileCalls = WeakHashMap<Any, Long>()
    private val authorProfileBodies = WeakHashMap<Any, Long>()
    private val supplementalBodyRead = ThreadLocal<Boolean>()
    private val searchContextInstalled = AtomicBoolean(false)

    private data class SearchCallContext(val client: Any, val request: Any, val url: String)

    /** 最近一次 API 请求的 Authorization 头（App 登录态），供简介兜底的 app-api 重取使用。 */
    fun authorizationToken(): String? = authHeader.get()

    /** 捕获的宿主 OkHttpClient 实例（真实发起过 API 请求的 client 优先），供模块借用 App 网络栈。 */
    fun hostClient(): Any? = hostClientRef.get()

    /** fromChain=true 表示来自真实请求链，永远覆盖；false 仅作首次兜底。 */
    private fun noteHostClient(client: Any?, fromChain: Boolean) {
        if (client == null) return
        HostConnections.noteClient(client)
        if (fromChain) {
            if (hostClientRef.get() == null) ModuleLog.i("ApiHooks", "host okhttp client captured (call chain)")
            hostClientRef.set(client)
        } else {
            if (hostClientRef.compareAndSet(null, client)) {
                ModuleLog.i("ApiHooks", "host okhttp client captured (builder)")
            }
        }
    }

    fun ensureInstalled(host: Host) {
        if (!installed.compareAndSet(false, true)) return
        val clazz = ReflectUtil.loadClass(host.classLoader, RESPONSE_BODY_CLASS)
        if (clazz == null) {
            ModuleLog.w("ApiHooks", "okhttp3.ResponseBody not found, api payload hooks skipped")
            installed.set(false)
            return
        }
        hookCharStream(clazz)
        hookString(clazz)
        hookBytes(clazz)
        hookSearchTrace(host)
        hookSearchResponseContext(host)
        hookClientCapture(host)
        PopularSearchRewrite.install(host)
        ModuleLog.i("ApiHooks", "response body hooks installed")
    }

    /** Associates a final response body with its originating search request, including cache responses. */
    private fun hookSearchResponseContext(host: Host) {
        if (!searchContextInstalled.compareAndSet(false, true)) return
        val clientClass = ReflectUtil.loadClass(host.classLoader, "okhttp3.OkHttpClient")
        val realCallClass = ReflectUtil.loadClass(host.classLoader, "okhttp3.internal.connection.RealCall")
        val newCall = clientClass?.let { ReflectUtil.findMethods(it, "newCall").firstOrNull { method -> method.parameterCount == 1 } }
        val response = realCallClass?.let {
            ReflectUtil.findMethods(it, "getResponseWithInterceptorChain\$okhttp").firstOrNull { method -> method.parameterCount == 0 }
        }
        if (newCall == null || response == null) {
            searchContextInstalled.set(false)
            ModuleLog.w("ApiHooks", "search response context hooks unavailable")
            return
        }
        try {
            XposedBridge.hookMethod(newCall, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val request = param.args.firstOrNull() ?: return
                    val url = ReflectUtil.invoke(request, ReflectUtil.findMethod(request.javaClass, "url"))?.toString() ?: return
                    if (SearchRequestPolicy.isSearchUrl(url))
                        param.setObjectExtra(SEARCH_CONTEXT_EXTRA, SearchCallContext(param.thisObject, request, url))
                    AuthorProfilePayload.authorId(
                        ReflectUtil.invoke(request, ReflectUtil.findMethod(request.javaClass, "method")) as? String ?: return,
                        url
                    )?.let { param.setObjectExtra(AUTHOR_PROFILE_CONTEXT_EXTRA, it) }
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    val context = param.getObjectExtra(SEARCH_CONTEXT_EXTRA) as? SearchCallContext
                    val authorId = param.getObjectExtra(AUTHOR_PROFILE_CONTEXT_EXTRA) as? Long
                    if (context == null && authorId == null) return
                    val call = param.result ?: return
                    if (context != null) synchronized(searchCalls) { searchCalls[call] = context }
                    authorId?.let {
                        synchronized(authorProfileCalls) { authorProfileCalls[call] = authorId }
                    }
                }
            })
            XposedBridge.hookMethod(response, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    synchronized(searchCalls) { searchCalls[param.thisObject] }?.let {
                        param.setObjectExtra(SEARCH_CONTEXT_EXTRA, it)
                    }
                    synchronized(authorProfileCalls) { authorProfileCalls[param.thisObject] }?.let {
                        param.setObjectExtra(AUTHOR_PROFILE_CONTEXT_EXTRA, it)
                    }
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    val context = param.getObjectExtra(SEARCH_CONTEXT_EXTRA) as? SearchCallContext
                    val authorId = param.getObjectExtra(AUTHOR_PROFILE_CONTEXT_EXTRA) as? Long
                    if (context == null && authorId == null) return
                    val result = param.result ?: return
                    val body = ReflectUtil.invoke(result, ReflectUtil.findMethod(result.javaClass, "body")) ?: return
                    if (context != null) synchronized(searchBodies) { searchBodies[body] = context }
                    authorId?.let {
                        synchronized(authorProfileBodies) { authorProfileBodies[body] = authorId }
                    }
                }
            })
            ModuleLog.i("ApiHooks", "search response context hooks installed")
        } catch (t: Throwable) {
            searchContextInstalled.set(false)
            ModuleLog.w("ApiHooks", "search response context hook failed", t)
        }
    }

    private fun hookSearchTrace(host: Host) {
        val clazz = ReflectUtil.loadClass(host.classLoader, SERVER_INTERCEPTOR_CLASS) ?: return
        val method = ReflectUtil.findMethods(clazz, "intercept")
            .firstOrNull { it.parameterCount == 1 } ?: return
        try {
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val chain = param.args?.firstOrNull() ?: return
                    captureClientFromChain(chain)
                    val request = ReflectUtil.invoke(chain, ReflectUtil.findMethod(chain.javaClass, "request")) ?: return
                    val auth = ReflectUtil.invoke(
                        request,
                        ReflectUtil.findMethod(request.javaClass, "header", String::class.java),
                        "Authorization"
                    ) as? String
                    if (!auth.isNullOrEmpty()) authHeader.set(auth)
                    val url = ReflectUtil.invoke(request, ReflectUtil.findMethod(request.javaClass, "url")) ?: return
                    val text = ReflectUtil.invoke(url, ReflectUtil.findMethod(url.javaClass, "toString")) as? String ?: return
                    if (!text.contains(SEARCH_PATH)) return
                    // 隐私：搜索词不出现在日志，只记路径。
                    ModuleLog.d("ApiHooks", "search request: ${text.substringBefore('?')}")
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    val response = param.result ?: return
                    val code = ReflectUtil.invoke(response, ReflectUtil.findMethod(response.javaClass, "code"))
                    val request = ReflectUtil.invoke(response, ReflectUtil.findMethod(response.javaClass, "request"))
                    val url = request?.let {
                        ReflectUtil.invoke(it, ReflectUtil.findMethod(it.javaClass, "url"))
                    }
                    val text = url?.let {
                        ReflectUtil.invoke(it, ReflectUtil.findMethod(it.javaClass, "toString")) as? String
                    } ?: return
                    if (!text.contains(SEARCH_PATH)) return
                    ModuleLog.d("ApiHooks", "search response: code=$code path=${text.substringBefore('?')}")
                }
            })
        } catch (t: Throwable) {
            ModuleLog.w("ApiHooks", "hook search trace failed", t)
        }
    }

    /**
     * 从 CallServerInterceptor 的 chain 反射拿真实发请求的 OkHttpClient
     * （OkHttp4: chain.call -> RealCall.client）。失败静默，由 builder 兜底。
     */
    private fun captureClientFromChain(chain: Any) {
        if (hostClientRef.get() != null) return
        try {
            val call = XposedHelpers.getObjectField(chain, "call") ?: return
            noteHostClient(XposedHelpers.getObjectField(call, "client"), fromChain = true)
        } catch (_: Throwable) {
        }
    }

    /** 兜底：捕获 OkHttpClient$Builder.build() 产物（App 启动期即触发，早于首个请求）。 */
    private fun hookClientCapture(host: Host) {
        val builderClass = ReflectUtil.loadClass(host.classLoader, "okhttp3.OkHttpClient\$Builder") ?: return
        val method = ReflectUtil.findMethods(builderClass, "build").firstOrNull { it.parameterCount == 0 } ?: return
        try {
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    noteHostClient(param.result, fromChain = false)
                }
            })
        } catch (t: Throwable) {
            ModuleLog.w("ApiHooks", "hook client capture failed", t)
        }
    }

    private fun trace(counter: java.util.concurrent.atomic.AtomicInteger, kind: String, text: String) {
        val index = counter.incrementAndGet()
        if (index <= TRACE_LIMIT) {
            // 隐私：只记长度与序号，不输出响应内容片段（可能含作品标题、作者等用户数据），
            // 也不再写 debug 响应体文件（1.0.4 及之前会落盘到 cacheDir/plp_bodies）。
            ModuleLog.i("ApiHooks", "$kind #$index (${text.length} chars)")
        }
    }

    private fun hookCharStream(clazz: Class<*>) {
        try {
            XposedHelpers.findAndHookMethod(clazz, "charStream", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (supplementalBodyRead.get() == true) return
                    val reader = param.result as? Reader ?: return
                    val text = readAll(reader) ?: return
                    trace(charStreamCalls, "charStream", text)
                    val output = processBody(text, param.thisObject) ?: text
                    param.result = StringReader(output)
                }
            })
        } catch (t: Throwable) {
            ModuleLog.w("ApiHooks", "hook charStream failed", t)
        }
    }

    private fun hookString(clazz: Class<*>) {
        try {
            XposedHelpers.findAndHookMethod(clazz, "string", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (supplementalBodyRead.get() == true) return
                    val original = param.result as? String ?: return
                    trace(stringCalls, "string", original)
                    val output = processBody(original, param.thisObject) ?: return
                    param.result = output
                }
            })
        } catch (t: Throwable) {
            ModuleLog.w("ApiHooks", "hook string failed", t)
        }
    }

    private fun hookBytes(clazz: Class<*>) {
        try {
            XposedHelpers.findAndHookMethod(clazz, "bytes", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (supplementalBodyRead.get() == true) return
                    val bytes = param.result as? ByteArray ?: return
                    val body = param.thisObject
                    val charset = readCharset(body)
                    val text = try {
                        String(bytes, charset)
                    } catch (_: Throwable) {
                        return
                    }
                    if (!text.trimStart().startsWith("{") && !text.trimStart().startsWith("[")) return
                    val output = processBody(text, param.thisObject) ?: return
                    param.result = output.toByteArray(charset)
                }
            })
        } catch (t: Throwable) {
            ModuleLog.w("ApiHooks", "hook bytes failed", t)
        }
    }

    private fun processBody(text: String, body: Any): String? {
        val context = searchContext(body)
        val previewAuthor = com.heihun.pixivplus.feature.filter.AuthorPreview.responseAuthor(body)
        val prepared = if (context != null && PayloadProcessor.searchAutoPagingEnabled && PayloadProcessor.rules.hasRules) {
            SearchPageExpander.expand(text, context.url, PayloadProcessor.rules, previewAuthor) { nextUrl ->
                fetchSearchPage(context, nextUrl)
            }
        } else text
        val authorId = authorProfileId(body)
        val withAuthorProfile = if (authorId != null) {
            AuthorProfileFix.restore(prepared, authorId)
        } else prepared
        return PayloadProcessor.process(withAuthorProfile, previewAuthor, isSearchResponse = context != null)
    }

    private fun authorProfileId(body: Any, depth: Int = 0,
                                seen: MutableSet<Any> = java.util.Collections.newSetFromMap(java.util.IdentityHashMap())): Long? {
        if (!seen.add(body) || depth > 3) return null
        synchronized(authorProfileBodies) { authorProfileBodies[body] }?.let { return it }
        var type: Class<*>? = body.javaClass
        while (type != null && type != Any::class.java) {
            for (field in type.declaredFields) {
                if (java.lang.reflect.Modifier.isStatic(field.modifiers) || field.type.name != RESPONSE_BODY_CLASS) continue
                val child = try { field.isAccessible = true; field.get(body) } catch (_: Throwable) { null } ?: continue
                authorProfileId(child, depth + 1, seen)?.let { return it }
            }
            type = type.superclass
        }
        return null
    }

    private fun searchContext(body: Any, depth: Int = 0, seen: MutableSet<Any> = java.util.Collections.newSetFromMap(java.util.IdentityHashMap())): SearchCallContext? {
        if (!seen.add(body) || depth > 3) return null
        synchronized(searchBodies) { searchBodies[body] }?.let { return it }
        var type: Class<*>? = body.javaClass
        while (type != null && type != Any::class.java) {
            for (field in type.declaredFields) {
                if (java.lang.reflect.Modifier.isStatic(field.modifiers) || field.type.name != RESPONSE_BODY_CLASS) continue
                val child = try { field.isAccessible = true; field.get(body) } catch (_: Throwable) { null } ?: continue
                searchContext(child, depth + 1, seen)?.let { return it }
            }
            type = type.superclass
        }
        return null
    }

    private const val AUTHOR_PROFILE_CONTEXT_EXTRA = "pixivplus_author_profile_id"

    private fun fetchSearchPage(context: SearchCallContext, url: String): String? {
        if (!SearchRequestPolicy.isSafeContinuation(context.url, url)) return null
        return try {
            val builder = ReflectUtil.invoke(context.request, ReflectUtil.findMethod(context.request.javaClass, "newBuilder")) ?: return null
            val setUrl = ReflectUtil.findMethod(builder.javaClass, "url", String::class.java) ?: return null
            if (ReflectUtil.invoke(builder, setUrl, url) == null) return null
            val request = ReflectUtil.invoke(builder, ReflectUtil.findMethod(builder.javaClass, "build")) ?: return null
            val newCall = ReflectUtil.findMethods(context.client.javaClass, "newCall").firstOrNull { it.parameterCount == 1 } ?: return null
            val call = ReflectUtil.invoke(context.client, newCall, request) ?: return null
            if (!SearchSupplementRateLimiter.acquirePermit()) return null
            val response = ReflectUtil.invoke(call, ReflectUtil.findMethod(call.javaClass, "execute")) ?: return null
            try {
                val code = ReflectUtil.invoke(response, ReflectUtil.findMethod(response.javaClass, "code")) as? Int
                if (code != 200) return null
                val body = ReflectUtil.invoke(response, ReflectUtil.findMethod(response.javaClass, "body")) ?: return null
                supplementalBodyRead.set(true)
                try {
                    ReflectUtil.invoke(body, ReflectUtil.findMethod(body.javaClass, "string")) as? String
                } finally {
                    supplementalBodyRead.remove()
                }
            } finally {
                ReflectUtil.invoke(response, ReflectUtil.findMethod(response.javaClass, "close"))
            }
        } catch (t: Throwable) {
            ModuleLog.w("ApiHooks", "supplemental search page failed (${t.javaClass.simpleName})")
            null
        }
    }

    private fun readCharset(body: Any?): java.nio.charset.Charset {
        return try {
            val method = ReflectUtil.findMethod(body?.javaClass ?: Any::class.java, "charset")
            val charset = ReflectUtil.invoke(body, method)
            if (charset is java.nio.charset.Charset) charset else Charsets.UTF_8
        } catch (_: Throwable) {
            Charsets.UTF_8
        }
    }

    private fun readAll(reader: Reader): String? {
        return try {
            val buffer = CharArray(8192)
            val builder = StringBuilder()
            while (true) {
                val read = reader.read(buffer)
                if (read < 0) break
                builder.append(buffer, 0, read)
            }
            builder.toString()
        } catch (t: Throwable) {
            ModuleLog.w("ApiHooks", "read body failed", t)
            null
        }
    }
}

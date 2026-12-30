package com.heihun.pixivplus.feature.history

import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.Runtime
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.net.HistoryPaging
import com.heihun.pixivplus.core.net.HistoryPayloadBuilder
import com.heihun.pixivplus.core.util.ReflectUtil
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.feature.ConfigurableFeature
import de.robv.android.xposed.XC_MethodHook
import com.heihun.pixivplus.feature.DiagnosticHookBridge as XposedBridge
import java.lang.reflect.Method
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

class BrowsingHistoryBridgeFeature : ConfigurableFeature(
    "history_bridge",
    "个人首页浏览记录联动",
    ConfigKeys.HISTORY_BRIDGE_ENABLED
) {

    private val hookedMethods = Collections.newSetFromMap(ConcurrentHashMap<Method, Boolean>())

    private companion object {
        const val BRIDGE_INTERCEPTOR = "okhttp3.internal.http.BridgeInterceptor"
        const val SERVER_INTERCEPTOR = "okhttp3.internal.http.CallServerInterceptor"
        const val RESPONSE_BODY = "okhttp3.ResponseBody"
        const val PATH_ILLUSTS = "/browsing-history/illusts"
        const val PATH_NOVELS = "/browsing-history/novels"
    }

    override fun hook(host: Host) {
        if (!HistoryBridgeHostContract.supports(host.versionName, host.versionCode)) return
        if (!HistoryBridgeHostContract.verify(host.classLoader)) {
            ModuleLog.w(displayName, "history response contract unavailable")
            return
        }
        val installed = hookInterceptor(host, BRIDGE_INTERCEPTOR)
        if (installed) ModuleLog.i(displayName, "${host.versionName} verified non-consuming history bridge installed")
        if (installed) com.heihun.pixivplus.feature.HookDiagnostics.installed()
    }

    private fun hookInterceptor(host: Host, className: String): Boolean {
        val clazz = ReflectUtil.loadClass(host.classLoader, className) ?: return false
        val chain = ReflectUtil.loadClass(host.classLoader, "okhttp3.Interceptor\$Chain") ?: return false
        val method = ReflectUtil.findMethod(clazz, "intercept", chain) ?: return false
        if (!hookedMethods.add(method)) return true
        return try {
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (param.hasThrowable()) return
                    val response = param.result ?: return
                    try {
                        inject(host, param, response)
                    } catch (t: Throwable) {
                        ModuleLog.w(displayName, "history bridge failed", t)
                    }
                }
            })
            ModuleLog.i(displayName, "interceptor hooked: $className")
            true
        } catch (t: Throwable) {
            ModuleLog.w(displayName, "interceptor hook failed: $className", t)
            false
        }
    }

    private fun inject(host: Host, param: XC_MethodHook.MethodHookParam, response: Any) {
        if (!bridgeEnabled()) return
        val url = requestUrl(param.args?.firstOrNull()) ?: return
        val kind = HistoryBridgeHostContract.kind(url) ?: return
        val code = ReflectUtil.invoke(response, ReflectUtil.findMethod(response.javaClass, "code")) as? Int ?: return
        if (code !in 200..299) return
        val listKey: String
        val types: List<String>
        when {
            kind == "illusts" -> {
                listKey = HistoryPayloadBuilder.KEY_ILLUSTS
                types = listOf("ILLUST", "MANGA")
            }
            kind == "novels" -> {
                listKey = HistoryPayloadBuilder.KEY_NOVELS
                types = listOf("NOVEL")
            }
            else -> return
        }
        val dao = Runtime.historyDaoOrNull() ?: return
        val offset = HistoryPaging.localOffsetOf(url)
        val limit = HistoryPaging.limitOf(url)
        val rows = dao.queryTypes(types, limit, offset)
        // 本地这一页没有记录时不要消费响应体，原样交还宿主。
        if (rows.isEmpty()) return
        val total = dao.countTypes(types)
        val body = ReflectUtil.invoke(response, ReflectUtil.findMethod(response.javaClass, "body")) ?: return
        // Peek leaves the original source readable even when merge/rebuild fails. Request one extra
        // byte to distinguish a complete bounded body from a truncated JSON prefix.
        val peek = ReflectUtil.invoke(response, ReflectUtil.findMethod(response.javaClass, "peekBody",
            Long::class.javaPrimitiveType!!), HistoryBridgeHostContract.MAX_BODY_BYTES + 1) ?: return
        val bytes = ReflectUtil.invoke(peek, ReflectUtil.findMethod(peek.javaClass, "bytes")) as? ByteArray ?: return
        if (bytes.size > HistoryBridgeHostContract.MAX_BODY_BYTES) return
        val text = bytes.toString(Charsets.UTF_8)
        val serverNext = serverNextUrl(text)
        val nextUrl = if (offset + limit < total) {
            // 以服务端 next_url 为基底，保留其游标 / offset，只附加本地分页参数。
            HistoryPaging.withLocalOffset(serverNext ?: url, offset + limit)
        } else {
            null
        }
        val profiles = Runtime.authorProfileDaoOrNull()
            ?.query(rows.mapNotNull { it.authorId })
            .orEmpty()
        val content = HistoryPayloadBuilder.mergeLocalHistory(
            text,
            listKey,
            rows,
            profiles,
            nextUrl
        ) ?: return
        if (content == text || !bridgeEnabled()) return
        val rebuilt = rebuildResponse(host, response, body, content) ?: return
        param.result = rebuilt
        ReflectUtil.invoke(body, ReflectUtil.findMethod(body.javaClass, "close"))
        if (content != text) {
            ModuleLog.i(
                displayName,
                "injected local history into $listKey " +
                    "(offset=$offset, limit=$limit, rows=${rows.size}, total=$total, " +
                    "next=$nextUrl, avatars=${profiles.count { it.value.avatarUrl != null }})"
            )
        }
    }

    private fun requestUrl(chain: Any?): String? {
        if (chain == null) return null
        val request = ReflectUtil.invoke(chain, ReflectUtil.findMethod(chain.javaClass, "request")) ?: return null
        val method = ReflectUtil.invoke(request, ReflectUtil.findMethod(request.javaClass, "method")) as? String ?: return null
        if (method != "GET") return null
        val url = ReflectUtil.invoke(request, ReflectUtil.findMethod(request.javaClass, "url")) ?: return null
        val text = url.toString()
        return text.takeIf { it.isNotBlank() }
    }

    /** 服务端响应里的 next_url；为空或非字符串时返回 null。 */
    private fun serverNextUrl(text: String): String? {
        return try {
            org.json.JSONObject(text)
                .optString("next_url")
                .takeIf { it.isNotBlank() && it != "null" }
        } catch (_: Throwable) {
            null
        }
    }

    private fun rebuildResponse(host: Host, response: Any, body: Any, content: String): Any? {
        val bodyClass = ReflectUtil.loadClass(host.classLoader, RESPONSE_BODY) ?: return null
        val contentType = ReflectUtil.invoke(body, ReflectUtil.findMethod(body.javaClass, "contentType"))
        val create = bodyClass.methods.firstOrNull { candidate ->
            candidate.name == "create" &&
                candidate.parameterCount == 2 &&
                candidate.parameterTypes[0].name == "okhttp3.MediaType" &&
                candidate.parameterTypes[1] == String::class.java
        } ?: return null
        val newBody = try {
            create.invoke(null, contentType, content)
        } catch (t: Throwable) {
            ModuleLog.w(displayName, "create response body failed", t)
            return null
        }
        val builder = ReflectUtil.invoke(response, ReflectUtil.findMethod(response.javaClass, "newBuilder")) ?: return null
        val bodySetter = ReflectUtil.findMethod(builder.javaClass, "body", bodyClass) ?: return null
        try {
            bodySetter.invoke(builder, newBody)
            val remove = ReflectUtil.findMethod(builder.javaClass, "removeHeader", String::class.java) ?: return null
            remove.invoke(builder, "Content-Length")
            remove.invoke(builder, "Content-Encoding")
        } catch (t: Throwable) {
            ModuleLog.w(displayName, "replace response body failed", t)
            return null
        }
        return ReflectUtil.invoke(builder, ReflectUtil.findMethod(builder.javaClass, "build"))
    }

    private fun bridgeEnabled(): Boolean {
        return try {
            val store = ConfigStoreRegistry.store
            isEnabled(store) && store.get(ConfigKeys.HISTORY_ENABLED)
        } catch (_: Throwable) {
            false
        }
    }
}

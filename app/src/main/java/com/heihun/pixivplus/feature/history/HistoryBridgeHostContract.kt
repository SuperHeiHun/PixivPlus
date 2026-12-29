package com.heihun.pixivplus.feature.history

import com.heihun.pixivplus.adapt.HostVersionProfile
import com.heihun.pixivplus.core.util.ReflectUtil as R
import java.net.URI

internal object HistoryBridgeHostContract {
    const val MAX_BODY_BYTES = 4L * 1024 * 1024
    fun supports(name: String, code: Long): Boolean = HostVersionProfile.forHost(name, code) != null
    fun kind(url: String): String? = try {
        val uri = URI(url)
        if (uri.scheme != "https" || uri.host != "app-api.pixiv.net" || uri.rawUserInfo != null ||
            uri.port !in listOf(-1, 443) || uri.rawFragment != null) null
        else when (uri.rawPath) {
            "/v1/user/browsing-history/illusts" -> "illusts"
            "/v1/user/browsing-history/novels" -> "novels"
            else -> null
        }
    } catch (_: Exception) { null }

    fun verify(loader: ClassLoader): Boolean = try {
        fun type(name: String) = Class.forName("okhttp3.$name", false, loader)
        fun method(owner: Class<*>, name: String, returns: Class<*>, vararg params: Class<*>) =
            check(R.findMethod(owner, name, *params)?.returnType == returns)
        val response = type("Response")
        val body = type("ResponseBody")
        val builder = type("Response\$Builder")
        method(response, "peekBody", body, Long::class.javaPrimitiveType!!)
        method(response, "body", body)
        method(response, "code", Int::class.javaPrimitiveType!!)
        method(response, "newBuilder", builder)
        method(body, "bytes", ByteArray::class.java)
        method(body, "contentType", type("MediaType"))
        method(body, "create", body, type("MediaType"), String::class.java)
        method(builder, "body", builder, body)
        method(builder, "removeHeader", builder, String::class.java)
        method(builder, "build", response)
        val interceptor = type("internal.http.BridgeInterceptor")
        method(interceptor, "intercept", response, type("Interceptor\$Chain"))
        true
    } catch (_: Throwable) { false }
}

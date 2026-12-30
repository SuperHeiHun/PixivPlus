package com.heihun.pixivplus.feature.caption

import android.app.Activity
import android.content.Intent
import android.text.Html
import android.text.method.LinkMovementMethod
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.net.ApiHooks
import com.heihun.pixivplus.core.net.PayloadProcessor
import com.heihun.pixivplus.core.net.ProxyHttp
import com.heihun.pixivplus.core.net.ProxySettings
import com.heihun.pixivplus.core.util.DetailActivityTracker
import com.heihun.pixivplus.core.util.EntityReader
import com.heihun.pixivplus.core.util.ReflectUtil
import com.heihun.pixivplus.core.util.DetailContentHostContract
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.feature.ConfigurableFeature
import com.heihun.pixivplus.ui.CaptionLinkifier
import de.robv.android.xposed.XC_MethodHook
import com.heihun.pixivplus.feature.DiagnosticHookBridge as XposedBridge
import org.json.JSONObject
import java.net.URL
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * 恢复被 Android 版 Pixiv 隐藏的插画简介。
 *
 * 官方为满足应用商店合规要求，会隐藏包含 URL 的简介文本。
 * 优先使用列表响应中的 description（PayloadProcessor 本地索引），
 * 索引中没有时再请求网页版 ajax 接口兜底。
 */
class CaptionFixFeature : ConfigurableFeature(
    "caption_fix",
    "插画简介修复",
    ConfigKeys.CAPTION_FIX
) {

    @Volatile
    private var enabled = true
    private var contract: DetailContentHostContract? = null
    private val translatedViews = java.util.WeakHashMap<View, Boolean>()
    private var captionTraceCount = 0

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "plp-caption").apply { isDaemon = true }
    }

    private val webCaptions = ConcurrentHashMap<Long, String>()
    private val inflight = Collections.newSetFromMap(ConcurrentHashMap<Long, Boolean>())
    private val retryAfter = ConcurrentHashMap<Long, Long>()

    private companion object {
        const val CAPTION_VIEW_CLASS =
            "jp.pxv.android.feature.component.androidview.DetailCaptionAndTagsView"
        const val PIXIV_ILLUST_CLASS = "jp.pxv.android.domain.commonentity.PixivIllust"
        const val WEB_API = "https://www.pixiv.net/ajax/illust/%d?lang=zh"
        const val WEB_REFERER = "https://www.pixiv.net/"
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        const val MAX_BODY_CHARS = 2 * 1024 * 1024
        const val RETRY_INTERVAL_MS = 10 * 60 * 1000L
        const val APPLY_RETRY_LIMIT = 5
        const val APPLY_RETRY_DELAY_MS = 600L
    }

    override fun hook(host: Host) {
        val mapping = DetailContentHostContract.forHost(host.versionName, host.versionCode) ?: return
        if (!mapping.verify(host.classLoader)) {
            ModuleLog.w(displayName, "caption recovery contract unavailable")
            return
        }
        contract = mapping
        enabled = isEnabled(ConfigStoreRegistry.store)
        PayloadProcessor.captionFixEnabled = enabled
        PayloadProcessor.captionSink = { id, caption -> onCaptionIndexed(id, caption) }
        PayloadProcessor.captionPrefetcher = { id -> kickPrefetch(id) }
        ApiHooks.ensureInstalled(host)
        hookDetailActivityIntents(host)

        val viewClass = ReflectUtil.loadClass(host.classLoader, CAPTION_VIEW_CLASS)
        val illustClass = ReflectUtil.loadClass(host.classLoader, mapping.profile.caption.illustClass)
        if (viewClass == null || illustClass == null) {
            ModuleLog.w(displayName, "caption view class not found, feature skipped")
            return
        }
        hookCaptionRender(viewClass, mapping)

        var installed = 0
        try {
            for (method in viewClass.declaredMethods) {
                val binding = mapping.profile.workBindings.firstOrNull { it.owner == viewClass.name && it.workType == "ILLUST" }
                if (binding != null) {
                    if (method.name != binding.method || method.parameterTypes.map { it.name } != binding.parameters) continue
                } else if (method.name != "setIllust" || method.parameterTypes.toList() != listOf(illustClass)) continue
                method.isAccessible = true
                XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (param.hasThrowable()) return
                        try {
                            val view = param.thisObject as? View ?: return
                            traceCaption(view, "binding")
                            if (translatedViews[view] == true) return
                            onIllustBound(param.thisObject as? View, param.args?.firstOrNull())
                        } catch (t: Throwable) {
                            ModuleLog.w(displayName, "caption fix failed", t)
                        }
                    }
                })
                installed++
            }
        } catch (t: Throwable) {
            ModuleLog.w(displayName, "hook setIllust failed", t)
        }

        if (installed == 0) {
            ModuleLog.w(displayName, "setIllust hook not installed")
        } else {
            ModuleLog.i(displayName, "${host.versionName} verified caption recovery hooks installed: $installed")
            com.heihun.pixivplus.feature.HookDiagnostics.installed()
        }
    }

    /** The host toggles/re-renders without guaranteeing a new work binding. Intercept the exact
     * native render call so an empty official translation cannot erase an available original. */
    private fun hookCaptionRender(viewClass: Class<*>, mapping: DetailContentHostContract) {
        val caption = mapping.profile.caption
        val params = if (caption.renderHasTranslationFlag)
            arrayOf(String::class.java, Boolean::class.javaPrimitiveType!!) else arrayOf(String::class.java)
        val method = ReflectUtil.findMethod(viewClass, caption.render, *params) ?: return
        XposedBridge.hookMethod(method, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val view = param.thisObject as? View ?: return
                val entity = mapping.captionEntity(view) ?: return
                if (entity.javaClass.name != caption.illustClass) return
                val raw = param.args[0] as? String ?: return
                val translated = caption.renderHasTranslationFlag && param.args.getOrNull(1) == true
                param.setObjectExtra("plp.caption.rawLength", raw.length)
                param.setObjectExtra("plp.caption.translated", translated)
                translatedViews[view] = CaptionRecoveryPolicy.protectsTranslation(translated, raw)
                if (!enabled) return
                val id = mapping.workId(entity) ?: return
                val fallback = CaptionRecoveryPolicy.fallback(raw, EntityReader.caption(entity),
                    PayloadProcessor.lookupCaption(id) ?: webCaptions[id]) ?: return
                param.args[0] = fallback
                // Original text must not be labelled as a translated caption/feedback target.
                if (caption.renderHasTranslationFlag) param.args[1] = false
                ModuleLog.i(displayName, "empty native caption fallback id=$id translated=$translated len=${fallback.length}")
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                if (param.hasThrowable() || !enabled) return
                val view = param.thisObject as? View ?: return
                traceCaption(view, "render", param.getObjectExtra("plp.caption.rawLength") as? Int ?: -1,
                    param.getObjectExtra("plp.caption.translated") == true)
                if (translatedViews[view] == true || !captionTextFromView(view).isNullOrBlank()) return
                val entity = mapping.captionEntity(view) ?: return
                if (entity.javaClass.name == caption.illustClass) onIllustBound(view, entity)
            }
        })
        ModuleLog.i(displayName, "${Host.versionName} verified empty-caption render fallback installed")
        ModuleLog.i(displayName, "bounded caption outcome trace installed")
    }

    /** Temporary outcome diagnostics: no caption contents, credentials or network requests. */
    private fun traceCaption(view: View, stage: String, rawLength: Int = -1, translated: Boolean = false) {
        if (!enabled || captionTraceCount >= CaptionTracePolicy.LIMIT) return
        val mapping = contract ?: return
        val entity = mapping.captionEntity(view) ?: return
        if (entity.javaClass.name != mapping.profile.caption.illustClass) return
        val id = mapping.workId(entity) ?: return
        logCaptionOutcome(view, id, stage, rawLength, translated)
        // A later bind or pager reuse must not be reported as the original render's outcome.
        view.post {
            if (enabled && mapping.captionEntity(view) === entity && mapping.matches(view, id)) {
                logCaptionOutcome(view, id, "$stage-post", rawLength, translated)
            }
        }
    }

    private fun logCaptionOutcome(view: View, id: Long, stage: String, rawLength: Int, translated: Boolean) {
        if (!CaptionTracePolicy.canRecord(captionTraceCount)) return
        captionTraceCount++
        try {
            val text = contract?.captionText(view) as? TextView
            val chain = ArrayList<String>()
            var node: View? = text ?: view
            repeat(CaptionTracePolicy.PARENT_LIMIT) {
                val current = node ?: return@repeat
                chain.add("${current.javaClass.simpleName}@${System.identityHashCode(current).toString(16)}:" +
                    "v${current.visibility},${current.width}x${current.height},a${current.alpha}")
                node = current.parent as? View
            }
            ModuleLog.i(displayName, "caption outcome #$captionTraceCount stage=$stage id=$id " +
                "view=${System.identityHashCode(view).toString(16)} rawLen=$rawLength translated=$translated " +
                "protected=${translatedViews[view] == true} textLen=${text?.text?.length ?: -1} " +
                "blank=${text?.text.isNullOrBlank()} attached=${view.isAttachedToWindow} shown=${text?.isShown} " +
                "maxLines=${text?.maxLines} chain=${chain.joinToString(">")}")
        } catch (t: Throwable) {
            ModuleLog.w(displayName, "caption outcome unavailable: ${t.javaClass.simpleName}")
        }
    }

    /** 同步获取简介（后台线程调用，供预取使用）。 */
    private fun fetchCaptionSync(id: Long): String? {
        // 优先借用 App 自身网络栈（代理 / DNS / TLS 与 App 完全一致，成功率最高）。
        fetchCaptionViaApp(id)?.let { return it }
        val cookie = readWebCookie()
        return fetchWebCaption(id, cookie)
    }

    private val DETAIL_ACTIVITY_CLASSES = arrayOf(
        "jp.pxv.android.feature.illustviewer.detail.IllustDetailSingleActivity",
        "jp.pxv.android.feature.illustviewer.detail.IllustDetailPagerActivity"
    )

    /** 详情 Activity 创建时从 intent 提前预取简介，与页面加载并行，避免响应或回填串行等待。 */
    private fun hookDetailActivityIntents(host: Host) {
        var installed = 0
        for (name in DETAIL_ACTIVITY_CLASSES) {
            val clazz = ReflectUtil.loadClass(host.classLoader, name) ?: continue
            try {
                XposedBridge.hookAllMethods(clazz, "onCreate", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val activity = param.thisObject as? Activity ?: return
                        val id = extractIllustIdFromIntent(activity.intent) ?: return
                        ModuleLog.d(displayName, "detail intent detected id=$id (${clazz.simpleName})")
                        kickPrefetch(id)
                    }
                })
                installed++
            } catch (t: Throwable) {
                ModuleLog.w(displayName, "hook detail activity intent failed: $name", t)
            }
        }
        if (installed > 0) {
            ModuleLog.i(displayName, "detail activity prefetch hooks installed: $installed")
        }
    }

    /** 深链 pixiv://illusts/{id} / 跳转 intent 中的作品 id。 */
    private fun extractIllustIdFromIntent(intent: Intent?): Long? {
        if (intent == null) return null
        return try {
            val data = intent.data
            val fromData = data?.lastPathSegment
                ?.takeIf { it.matches(Regex("\\d{4,15}")) }
                ?.toLongOrNull()
            if (fromData != null && fromData > 0L) return fromData
            val extras = intent.extras ?: return null
            for (key in extras.keySet()) {
                if (!key.lowercase().contains("illust")) continue
                val value = extras.get(key) ?: continue
                val id = when (value) {
                    is Long -> value
                    is Int -> value.toLong()
                    is String -> value.toLongOrNull()
                    else -> null
                } ?: continue
                if (id in 1000..999_999_999_999L) return id
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    /** 异步预取：去重后立即返回，结果写入缓存并回填当前详情页。 */
    private fun kickPrefetch(id: Long) {
        if (!enabled) return
        if (id <= 0L) return
        if (!webCaptions[id].isNullOrEmpty()) return
        if (!PayloadProcessor.lookupCaption(id).isNullOrEmpty()) return
        if (!inflight.add(id)) return
        executor.execute {
            try {
                val caption = fetchCaptionSync(id) ?: return@execute
                if (webCaptions.size > 2000) webCaptions.clear()
                webCaptions[id] = caption
                // 仅在详情页确实打开时写入注入索引，防止 intent 误判的 id 污染缓存。
                if (DetailActivityTracker.get() != null) {
                    PayloadProcessor.rememberCaption(id, caption)
                }
                applyToCurrentActivity(id, caption, "prefetch", 0)
            } finally {
                inflight.remove(id)
            }
        }
    }

    /** 借用宿主 OkHttpClient 获取简介（web-api / app-api，网络路径与 App 相同）。 */
    private fun fetchCaptionViaApp(id: Long): String? {
        // okhttp 类必须从宿主 classLoader 加载（模块 classLoader 里没有）。
        val loader = Host.classLoader
        val requestBuilderClass = ReflectUtil.loadClass(loader, "okhttp3.Request\$Builder") ?: return null
        val requestClass = ReflectUtil.loadClass(loader, "okhttp3.Request") ?: return null
        val callClass = ReflectUtil.loadClass(loader, "okhttp3.Call") ?: return null
        val responseClass = ReflectUtil.loadClass(loader, "okhttp3.Response") ?: return null
        val clientClass = ReflectUtil.loadClass(loader, "okhttp3.OkHttpClient") ?: return null
        val bodyClass = ReflectUtil.loadClass(loader, "okhttp3.ResponseBody") ?: return null

        val client = ApiHooks.hostClient() ?: try {
            clientClass.getDeclaredConstructor().newInstance()
        } catch (_: Throwable) {
            return null
        }
        val source = if (ApiHooks.hostClient() != null) "host" else "fresh"
        ModuleLog.i(displayName, "caption fetch via app client=$source id=$id")
        val token = ApiHooks.authorizationToken()
        val headers = mapOf(
            "User-Agent" to USER_AGENT,
            "Accept" to "application/json, text/plain, */*",
            "Accept-Language" to "zh-CN,zh;q=0.9,ja;q=0.8,en;q=0.7",
            "Referer" to WEB_REFERER
        )
        // web-api 优先：被屏蔽作品 app-api 必然返回空 caption，先查 app-api 纯浪费一个 RTT。
        for (url in listOf(
            String.format(java.util.Locale.ROOT, WEB_API, id),
            "https://app-api.pixiv.net/v1/illust/detail?illust_id=$id"
        )) {
            try {
                val builder = requestBuilderClass.getDeclaredConstructor().newInstance()
                ReflectUtil.invoke(builder, ReflectUtil.findMethod(requestBuilderClass, "url", String::class.java), url)
                for ((name, value) in headers) {
                    ReflectUtil.invoke(
                        builder,
                        ReflectUtil.findMethod(requestBuilderClass, "header", String::class.java, String::class.java),
                        name, value
                    )
                }
                if (url.contains("app-api") && !token.isNullOrEmpty()) {
                    ReflectUtil.invoke(
                        builder,
                        ReflectUtil.findMethod(requestBuilderClass, "header", String::class.java, String::class.java),
                        "Authorization", token
                    )
                }
                val request = ReflectUtil.invoke(builder, ReflectUtil.findMethod(requestBuilderClass, "build")) ?: continue
                val call = ReflectUtil.invoke(client, ReflectUtil.findMethod(clientClass, "newCall", requestClass), request) ?: continue
                val response = ReflectUtil.invoke(call, ReflectUtil.findMethod(callClass, "execute")) ?: continue
                try {
                    val code = ReflectUtil.invoke(response, ReflectUtil.findMethod(responseClass, "code")) as? Int
                    if (code != 200) continue
                    val body = ReflectUtil.invoke(response, ReflectUtil.findMethod(responseClass, "body"))
                    val text = body?.let { ReflectUtil.invoke(it, ReflectUtil.findMethod(bodyClass, "string")) as? String } ?: continue
                    if (url.contains("app-api")) {
                        val root = JSONObject(text)
                        if (root.optBoolean("error", false)) continue
                        val cap = root.optJSONObject("illust")?.optString("caption").orEmpty()
                        if (cap.isNotEmpty()) {
                            ModuleLog.i(displayName, "caption fetched via app-api id=$id len=${cap.length}")
                            return cap
                        }
                    } else {
                        val root = JSONObject(text)
                        if (root.optBoolean("error", false)) continue
                        val cap = root.optJSONObject("body")?.optString("description").orEmpty()
                        if (cap.isNotEmpty()) {
                            ModuleLog.i(displayName, "caption fetched via web-api id=$id len=${cap.length}")
                            return cap
                        }
                    }
                } finally {
                    try {
                        ReflectUtil.invoke(response, ReflectUtil.findMethod(responseClass, "close"))
                    } catch (_: Throwable) {
                    }
                }
            } catch (t: Throwable) {
                ModuleLog.w(displayName, "caption fetch via app failed id=$id: ${t.javaClass.simpleName}: ${t.message}")
            }
        }
        return null
    }

    override fun onConfigChanged(host: Host) {
        enabled = isEnabled(ConfigStoreRegistry.store)
        PayloadProcessor.captionFixEnabled = enabled
        PayloadProcessor.captionSink = if (enabled) ({ id, caption -> onCaptionIndexed(id, caption) }) else null
        retryAfter.clear()
        ModuleLog.i(displayName, "插画简介修复已${if (enabled) "开启" else "关闭"}")
    }

    /**
     * 详情 / 列表响应把更长简介写入索引后，回填当前正在浏览的详情页。
     *
     * 首次打开被屏蔽简介的作品时，setIllust 触发早于详情响应：当时本地索引
     * 为空、网页兜底可能不可用，简介只能等索引建立后由这里补渲染。
     */
    private fun onCaptionIndexed(id: Long, caption: String) {
        if (!enabled) return
        if (caption.isBlank()) return
        applyToCurrentActivity(id, caption, "detail", 0)
    }

    /**
     * 回填当前详情页上所有绑定该作品的 caption view。
     * 详情 UI 可能尚未构建（响应注入早于 App 首次绑定）或部分实例尚未绑定，
     * 找不到任何实例时短暂重试。
     */
    private fun applyToCurrentActivity(id: Long, caption: String, source: String, attempt: Int) {
        val activity = DetailActivityTracker.get()
        if (activity == null) {
            scheduleApplyRetry(id, caption, source, attempt)
            return
        }
        try {
            activity.runOnUiThread {
                try {
                    val views = findCurrentCaptionViews(activity, id)
                    if (views.isEmpty()) {
                        scheduleApplyRetry(id, caption, source, attempt)
                        return@runOnUiThread
                    }
                    for (view in views) {
                        val rendered = captionTextFromView(view)
                        if (rendered != null && rendered.length >= caption.length) continue
                        ModuleLog.i(
                            displayName,
                            "applying caption to view id=$id source=$source len=${caption.length}"
                        )
                        applyCaption(view, id, caption, source, caption.length)
                    }
                } catch (t: Throwable) {
                    ModuleLog.w(displayName, "apply indexed caption failed id=$id", t)
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun scheduleApplyRetry(id: Long, caption: String, source: String, attempt: Int) {
        if (attempt >= APPLY_RETRY_LIMIT) return
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            applyToCurrentActivity(id, caption, source, attempt + 1)
        }, APPLY_RETRY_DELAY_MS)
    }

    private fun findCurrentCaptionViews(activity: Activity, id: Long): List<View> {
        return findCaptionViews(activity.window?.decorView).filter { view ->
            contract?.matches(view, id) == true && view.isAttachedToWindow && translatedViews[view] != true
        }
    }

    private fun findCaptionViews(root: View?): List<View> {
        val result = ArrayList<View>()
        collectCaptionViews(root, result)
        return result
    }

    private fun collectCaptionViews(root: View?, out: MutableList<View>) {
        if (root == null) return
        if (root.javaClass.name == CAPTION_VIEW_CLASS) {
            out.add(root)
            return
        }
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) {
                collectCaptionViews(root.getChildAt(index), out)
            }
        }
    }

    /** 读取简介控件上已渲染的文本（简介修复恢复后的内容）。 */
    private fun captionTextFromView(view: View): String? {
        return try {
            val textId = view.resources.getIdentifier(
                "caption_text_view",
                "id",
                view.context.packageName
            )
            if (textId != 0) {
                view.findViewById<TextView>(textId)?.text?.toString()?.let { text ->
                    if (text.isNotBlank()) return text
                }
            }
            val textView = contract?.captionText(view) as? TextView ?: return null
            textView.text?.toString()?.takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            null
        }
    }

    private fun onIllustBound(view: View?, entity: Any?) {
        if (!enabled || view == null || entity == null) return
        val id = readId(entity) ?: return
        if (id <= 0L) return

        val current = EntityReader.caption(entity)
        val currentLen = current?.length ?: 0
        val local = PayloadProcessor.lookupCaption(id)
        val localLen = local?.length ?: 0

        if (currentLen == 0) {
            ModuleLog.d(displayName, "empty caption id=$id indexLen=$localLen")
        }
        if (local != null && localLen > currentLen) {
            applyCaption(view, id, local, "index", localLen)
            return
        }
        if (currentLen > 0) return

        // 本地索引没有可用简介时，使用网页接口兜底。
        val cached = webCaptions[id]
        if (cached != null) {
            applyCaption(view, id, cached, "cache", cached.length)
            return
        }
        requestWebCaption(view, id)
    }

    private fun requestWebCaption(view: View, id: Long) {
        val throttledUntil = retryAfter[id] ?: 0L
        if (throttledUntil > System.currentTimeMillis()) return
        if (!inflight.add(id)) return

        val cookie = readWebCookie()
        executor.execute {
            try {
                val caption = fetchWebCaption(id, cookie)
                if (caption.isNullOrEmpty()) {
                    retryAfter[id] = System.currentTimeMillis() + RETRY_INTERVAL_MS
                    return@execute
                }
                if (webCaptions.size > 2000) webCaptions.clear()
                webCaptions[id] = caption
                PayloadProcessor.rememberCaption(id, caption)
                // PagerActivity 多个 view 实例（当前页 + 预绑定页）可能绑定同一作品，
                // 必须遍历全部实例渲染，只渲染引用的那个会漏掉用户屏幕上的页面。
                applyToCurrentActivity(id, caption, "web", 0)
            } finally {
                inflight.remove(id)
            }
        }
    }

    private fun applyCaption(
        view: View,
        expectedId: Long,
        caption: String,
        source: String,
        sourceLength: Int
    ) {
        view.post {
            try {
                if (!enabled || !view.isAttachedToWindow || translatedViews[view] == true) return@post
                val currentEntity = contract?.captionEntity(view)
                val currentId = currentEntity?.let { readId(it) } ?: 0L
                if (currentId != expectedId) return@post

                val existing = currentEntity?.let { EntityReader.caption(it) }
                val existingLen = existing?.length ?: 0
                if (caption.length <= existingLen && !captionTextFromView(view).isNullOrBlank()) return@post

                if (!render(view, caption)) {
                    ModuleLog.w(displayName, "caption render method not found id=$expectedId")
                    return@post
                }
                view.requestLayout()
                view.invalidate()
                traceCaption(view, "restore", caption.length)
                ModuleLog.i(
                    displayName,
                    "restored caption id=$expectedId source=$source " +
                        "appLen=$existingLen sourceLen=$sourceLength"
                )
            } catch (t: Throwable) {
                ModuleLog.w(displayName, "apply caption failed id=$expectedId", t)
            }
        }
    }

    private fun render(view: View, caption: String): Boolean {
        val linksEnabled = ConfigStoreRegistry.store.get(ConfigKeys.CAPTION_LINKS_ENABLED)
        // 原始 HTML 保留 href 与格式；宿主只删除外链 URLSpan，并不删除显示文字。
        val safe = caption
        val mapping = contract?.profile?.caption ?: return false
        val parameters = if (mapping.renderHasTranslationFlag)
            arrayOf(String::class.java, Boolean::class.javaPrimitiveType!!) else arrayOf(String::class.java)
        val method = ReflectUtil.findMethod(view.javaClass, mapping.render, *parameters)
        if (method != null) {
            method.isAccessible = true
            if (mapping.renderHasTranslationFlag) method.invoke(view, safe, false) else method.invoke(view, safe)
            return true
        }
        val captionTextView = findCaptionTextView(view) ?: return false
        captionTextView.movementMethod = LinkMovementMethod.getInstance()
        captionTextView.text = Html.fromHtml(safe, 0)
        CaptionLinkifier.apply(captionTextView, safe, linksEnabled)
        return true
    }

    private fun findCaptionTextView(view: View): TextView? {
        val id = view.resources.getIdentifier("caption_text_view", "id", view.context.packageName)
        if (id != 0) {
            val found = view.findViewById<TextView>(id)
            if (found != null) return found
        }
        return contract?.captionText(view) as? TextView
    }

    private fun readId(entity: Any): Long? {
        val method = ReflectUtil.findMethod(entity.javaClass, "getId") ?: return null
        return ReflectUtil.invoke(entity, method) as? Long
    }

    private fun readWebCookie(): String? {
        return try {
            android.webkit.CookieManager.getInstance().getCookie("https://www.pixiv.net")
        } catch (t: Throwable) {
            ModuleLog.w(displayName, "read web cookie failed: ${t.javaClass.simpleName}")
            null
        }
    }

    private fun fetchWebCaption(id: Long, cookie: String?): String? {
        return try {
            val store = ConfigStoreRegistry.store
            val spec = ProxySettings.current(store)
            val headers = linkedMapOf(
                "Referer" to WEB_REFERER,
                "User-Agent" to USER_AGENT,
                "Accept" to "application/json, text/plain, */*",
                "Accept-Language" to "zh-CN,zh;q=0.9,ja;q=0.8,en;q=0.7"
            )
            if (!cookie.isNullOrEmpty()) {
                headers["Cookie"] = cookie
            }
            ModuleLog.d(displayName, "web caption fetch id=$id proxy=${ProxySettings.describe(spec)}")
            val response = ProxyHttp.get(
                store = store,
                url = URL(String.format(java.util.Locale.ROOT, WEB_API, id)),
                headers = headers,
                maxBodyChars = MAX_BODY_CHARS
            ) ?: return null
            if (response.code != 200) {
                ModuleLog.w(displayName, "web caption http ${response.code} id=$id")
                return null
            }
            val root = JSONObject(response.body)
            if (root.optBoolean("error", false)) {
                ModuleLog.w(displayName, "web caption error id=$id message=${root.optString("message")}")
                return null
            }
            root.optJSONObject("body")?.optString("description")?.ifEmpty { null }
        } catch (t: Throwable) {
            ModuleLog.w(displayName, "web caption fetch failed id=$id: ${t.javaClass.simpleName}: ${t.message}")
            null
        }
    }
}

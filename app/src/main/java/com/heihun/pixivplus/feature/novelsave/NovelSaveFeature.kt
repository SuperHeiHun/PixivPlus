package com.heihun.pixivplus.feature.novelsave

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebView
import android.widget.Toast
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.WorkContext
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.config.ConfigStore
import com.heihun.pixivplus.core.i18n.CommonText as C
import com.heihun.pixivplus.core.i18n.WorkText as W
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.novel.NovelBlock
import com.heihun.pixivplus.core.novel.NovelExtractor
import com.heihun.pixivplus.core.novel.NovelMarkers
import com.heihun.pixivplus.core.novel.NovelPdfWriter
import com.heihun.pixivplus.core.net.ProxyHttp
import com.heihun.pixivplus.core.translate.NovelText
import com.heihun.pixivplus.core.translate.NovelTranslation
import com.heihun.pixivplus.core.translate.Translator
import com.heihun.pixivplus.core.task.TaskExecution
import com.heihun.pixivplus.core.task.TaskManager
import com.heihun.pixivplus.core.task.TaskKind
import com.heihun.pixivplus.core.task.TaskCancelledException
import com.heihun.pixivplus.core.util.MenuHooks
import com.heihun.pixivplus.core.util.FeatureMenuOrder
import com.heihun.pixivplus.core.util.ReflectUtil
import com.heihun.pixivplus.core.util.ForegroundActivityTracker
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.feature.ConfigurableFeature
import com.heihun.pixivplus.ui.panel.ChoiceDialog
import de.robv.android.xposed.XC_MethodHook
import com.heihun.pixivplus.feature.DiagnosticHookBridge as XposedBridge
import org.json.JSONArray
import org.json.JSONTokener
import java.lang.reflect.Method
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * 在小说阅读页的工具栏菜单中提供「保存为 PDF」「保存为 TXT」。
 *
 * 正文直接从阅读页已加载的 WebView DOM 中提取（不依赖额外网络请求，
 * 登录限定 / R-18 作品同样可用）；PDF 兼容带插图的作品，TXT 只保留文本。
 * 首次保存时通过系统文件夹选择器让用户选择保存位置（SAF tree URI，
 * 持久授权），之后沿用该位置。
 */
class NovelSaveFeature : ConfigurableFeature(
    "novel_save",
    "小说保存",
    ConfigKeys.NOVEL_SAVE_ENABLED
) {

    override fun onLanguageChanged(host: Host) {
        currentActivity?.window?.decorView?.let { view ->
            view.removeCallbacks(pollTask)
            view.post(pollTask)
        }
    }

    private companion object {
        const val NOVEL_TEXT_ACTIVITY =
            "jp.pxv.android.feature.novelviewer.noveltext.NovelTextActivity"
        const val POLL_INTERVAL_MS = 700L

        const val ID_SAVE_PDF = 0x00f20001
        const val ID_SAVE_TXT = 0x00f20002

        const val WEB_REFERER = "https://www.pixiv.net/"
        const val WEB_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        const val MAX_IMAGE_BYTES = 24 * 1024 * 1024
        const val MAX_IMAGES = 60

        const val MIME_PDF = "application/pdf"
        const val MIME_TXT = "text/plain"
    }

    private class SaveException(message: String) : Exception(message)

    @Volatile
    private var currentActivity: Activity? = null

    private val hookedMethods = Collections.newSetFromMap(ConcurrentHashMap<Method, Boolean>())
    private var contract: NovelSaveHostContract? = null

    override fun hook(host: Host) {
        val mapping = NovelSaveHostContract.forHost(host.versionName, host.versionCode) ?: return
        if (!mapping.verify(host.classLoader)) {
            ModuleLog.w(displayName, "novel reader contract unavailable")
            return
        }
        contract = mapping
        ForegroundActivityTracker.install(host.application)
        MenuHooks.installClickHook(host, hookedMethods, displayName) { item ->
            when (item.itemId) {
                ID_SAVE_PDF -> {
                    onClick(currentActivity, asPdf = true)
                    true
                }
                ID_SAVE_TXT -> {
                    onClick(currentActivity, asPdf = false)
                    true
                }
                else -> false
            }
        }
        hookActivityLifecycle(host)
        ModuleLog.i(displayName, "${host.versionName} verified reader/target novel save hooks installed")
        com.heihun.pixivplus.feature.HookDiagnostics.installed()
    }

    // ------------------------------------------------------------------
    // 菜单注入
    // ------------------------------------------------------------------

    private val pollTask = object : Runnable {
        override fun run() {
            val activity = currentActivity ?: return
            try {
                val toolbar = contract?.toolbar(activity) as? View
                val menu = toolbar?.let(MenuHooks::readMenu)
                if (menu != null) {
                    val enabled = isEnabled(ConfigStoreRegistry.store)
                    if (enabled) {
                        var changed = MenuHooks.ensureItem(menu, ID_SAVE_PDF, FeatureMenuOrder.SAVE_PDF, W.SAVE_PDF())
                        changed = MenuHooks.ensureItem(menu, ID_SAVE_TXT, FeatureMenuOrder.SAVE_TXT, W.SAVE_TXT()) || changed
                        if (changed) {
                            ModuleLog.i(displayName, "novel save menu added (total=${menu.size()})")
                        }
                    }
                    menu.findItem(ID_SAVE_PDF)?.isVisible = enabled
                    menu.findItem(ID_SAVE_TXT)?.isVisible = enabled
                }
            } catch (t: Throwable) {
                ModuleLog.w(displayName, "menu injection failed", t)
            }
            activity.window?.decorView?.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    private fun hookActivityLifecycle(host: Host) {
        val clazz = ReflectUtil.loadClass(host.classLoader, NOVEL_TEXT_ACTIVITY)
        if (clazz == null) {
            ModuleLog.w(displayName, "NovelTextActivity not found, novel save disabled")
            return
        }
        val onResume = ReflectUtil.findMethod(clazz, "onResume")
        if (onResume != null && hookedMethods.add(onResume)) {
            XposedBridge.hookMethod(onResume, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    // onResume 声明在公共基类上，必须校验真实类型，避免其他页面也被轮询注入。
                    if (param.thisObject?.javaClass?.name != NOVEL_TEXT_ACTIVITY) return
                    val activity = param.thisObject as? Activity ?: return
                    currentActivity = activity
                    activity.window?.decorView?.removeCallbacks(pollTask)
                    activity.window?.decorView?.postDelayed(pollTask, 400L)
                }
            })
        }
        val onPause = ReflectUtil.findMethod(clazz, "onPause")
        if (onPause != null && hookedMethods.add(onPause)) {
            XposedBridge.hookMethod(onPause, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (param.thisObject?.javaClass?.name != NOVEL_TEXT_ACTIVITY) return
                    val activity = param.thisObject as? Activity ?: return
                    activity.window?.decorView?.removeCallbacks(pollTask)
                    if (currentActivity === activity) currentActivity = null
                }
            })
        }
    }

    // ------------------------------------------------------------------
    // 保存流程
    // ------------------------------------------------------------------

    private fun onClick(activity: Activity?, asPdf: Boolean) {
        if (activity == null || !ForegroundActivityTracker.isResumed(activity)) return
        if (!isEnabled(ConfigStoreRegistry.store)) return
        val id = novelId(activity)
        if (id <= 0L) {
            toast(activity, W.NOVEL_ID_MISSING())
            return
        }
        val webView = content(activity)
        if (webView == null) {
            toast(activity, W.NOVEL_CONTENT_MISSING())
            return
        }
        ChoiceDialog.show(
            activity,
            W.CHOOSE_SAVE_CONTENT(),
            listOf(W.SAVE_ORIGINAL_TEXT(), W.SAVE_TRANSLATION(Translator.targetOf(ConfigStoreRegistry.store).label)),
            selectedIndex = -1
        ) { selected ->
            if (!isCurrent(activity, id, webView)) return@show
            val translated = selected == 1
            if (translated && !ConfigStoreRegistry.store.get(ConfigKeys.TRANSLATE_ENABLED)) {
                toast(activity, W.TRANSLATION_DISABLED())
            } else {
                chooseFolderAndSave(activity, id, asPdf, translated)
            }
        }
    }

    private fun chooseFolderAndSave(activity: Activity, id: Long, asPdf: Boolean, translated: Boolean) {
        extractAndSave(activity, id, asPdf, translated)
    }

    private fun novelId(activity: Activity): Long {
        return contract?.novelId(activity) ?: 0L
    }

    private fun content(activity: Activity): WebView? = (contract?.content(activity) as? WebView)
        ?.takeIf { it.isAttachedToWindow && it.isShown }

    private fun isCurrent(activity: Activity, id: Long, webView: WebView): Boolean =
        activity === currentActivity && !activity.isFinishing && !activity.isDestroyed &&
            ForegroundActivityTracker.isResumed(activity) && isEnabled(ConfigStoreRegistry.store) &&
            id > 0 && novelId(activity) == id && content(activity) === webView

    private fun extractAndSave(activity: Activity, id: Long, asPdf: Boolean, translated: Boolean) {
        val webView = content(activity)
        if (webView == null) {
            toast(activity, W.NOVEL_CONTENT_MISSING())
            return
        }
        if (!isCurrent(activity, id, webView)) return
        toast(activity, W.READ_NOVEL())
        try {
            webView.evaluateJavascript(NovelExtractor.EXTRACT_SCRIPT) { raw ->
                if (!isCurrent(activity, id, webView)) return@evaluateJavascript
                try {
                    val decoded = JSONTokener(raw ?: "null").nextValue()
                    val tokens = when (decoded) {
                        is JSONArray -> decoded
                        is String -> try {
                            JSONArray(decoded)
                        } catch (_: Throwable) {
                            null
                        }
                        else -> null
                    }
                    val blocks = if (tokens != null) NovelExtractor.blocksFromTokens(tokens) else emptyList()
                    if (blocks.isEmpty()) {
                        toast(activity, W.NOVEL_WAIT_FOR_LOAD())
                        return@evaluateJavascript
                    }
                    startSave(activity, id, blocks, asPdf, translated)
                } catch (t: Throwable) {
                    ModuleLog.w(displayName, "parse extracted content failed", t)
                    toast(activity, W.NOVEL_PARSE_FAILED(t.message ?: t.javaClass.simpleName))
                }
            }
        } catch (t: Throwable) {
            ModuleLog.w(displayName, "extract content failed", t)
            toast(activity, W.NOVEL_READ_FAILED(t.message ?: t.javaClass.simpleName))
        }
    }

    private fun startSave(activity: Activity, id: Long, blocks: List<NovelBlock>, asPdf: Boolean, translated: Boolean) {
        val format = if (asPdf) "PDF" else "TXT"
        toast(activity, if (translated) W.TRANSLATE_FOR_EXPORT() else W.GENERATE_NOVEL_EXPORT(format))
        val appContext = activity.applicationContext
        val snapshot = WorkContext.current?.takeIf { it.id == id }
        val title = snapshot?.title?.takeIf { it.isNotBlank() } ?: "novel_$id"
        val author = snapshot?.authorName.orEmpty()
        val task = TaskManager.begin(TaskKind.DOWNLOAD, W.NOVEL_EXPORT(format, title), id, "NOVEL")
        Thread({
            var result: com.heihun.pixivplus.core.media.SavedFile? = null
            var error: String? = null
            try {
                result = task.execute {
                    val outputBlocks = if (translated) {
                        NovelText.toBlocks(NovelTranslation.translate(ConfigStoreRegistry.store, blocks) { done, total ->
                            TaskExecution.progress(W.TRANSLATE_FOR_EXPORT_PROGRESS(done, total), done, total)
                        })
                    } else blocks
                    TaskExecution.progress(W.GENERATE_NOVEL_EXPORT(format))
                    save(appContext, id, title, author, outputBlocks, asPdf, translated).also {
                        task.recordFiles(listOf(it))
                    }
                }
                ModuleLog.i(displayName, "novel saved id=$id pdf=$asPdf file=$result")
            } catch (t: Throwable) {
                error = if (t is TaskCancelledException) C.CANCELLED() else t.message ?: t.javaClass.simpleName
                ModuleLog.w(displayName, "novel save failed id=$id", t)
            }
            runOnUi(activity) {
                if (result != null) {
                    toast(activity, C.SAVED(result!!.name))
                } else {
                    toast(activity, C.SAVE_FAILED(error ?: C.UNKNOWN_ERROR()))
                }
            }
        }, "plp-novel-save").apply { isDaemon = true }.start()
    }

    private fun runOnUi(activity: Activity, block: () -> Unit) {
        try {
            activity.runOnUiThread(block)
        } catch (_: Throwable) {
        }
    }

    private fun save(
        context: Context,
        id: Long,
        title: String,
        author: String,
        blocks: List<NovelBlock>,
        asPdf: Boolean,
        translated: Boolean
    ): com.heihun.pixivplus.core.media.SavedFile {
        val store = ConfigStoreRegistry.store
        val treeUriText = store.get(ConfigKeys.NOVEL_SAVE_FOLDER_URI)
        val treeUri = Uri.parse(treeUriText)

        val sourceUrl = "https://www.pixiv.net/novel/show.php?id=$id"
        val suffix = if (translated) "_译文_${Translator.targetOf(store).code}" else ""
        val fileName = "小说_${NovelMarkers.safeFileName(title, "novel_$id")}_$id$suffix"

        if (asPdf) {
            val labels = NovelMarkers.imageLabels(blocks)
            val images = downloadImages(store, blocks)
            val bytes = NovelPdfWriter.write(
                title = title,
                author = author,
                sourceUrl = sourceUrl,
                blocks = blocks,
                images = images,
                labels = labels
            )
            return writeDocument(context, treeUri, "$fileName.pdf", MIME_PDF, bytes)
        }
        val text = NovelMarkers.toPlainText(title, author, sourceUrl, blocks)
        return writeDocument(context, treeUri, "$fileName.txt", MIME_TXT, text.toByteArray(Charsets.UTF_8))
    }

    // ------------------------------------------------------------------
    // 图片下载（PDF 用）
    // ------------------------------------------------------------------

    private fun downloadImages(store: ConfigStore, blocks: List<NovelBlock>): Map<String, Bitmap?> {
        val result = HashMap<String, Bitmap?>()
        val seen = HashSet<String>()
        var count = 0
        val total = minOf(MAX_IMAGES, blocks.count { it is NovelBlock.Picture })
        for (block in blocks) {
            TaskExecution.check()
            if (block !is NovelBlock.Picture) continue
            if (count >= MAX_IMAGES) break
            count++
            TaskExecution.progress(W.NOVEL_IMAGE_PROGRESS(count, total), count, total)
            val key = NovelMarkers.imageKey(block)
            if (!seen.add(key)) continue
            result[key] = downloadBitmapAny(store, block.url)
        }
        return result
    }

    /** 优先走模块网络栈（含代理设置），失败时退回宿主网络栈（系统 / App 代理）。 */
    private fun downloadBitmapAny(store: ConfigStore, url: String): Bitmap? {
        downloadBitmap(store, url)?.let { return it }
        TaskExecution.check()
        return downloadBitmapHost(url)
    }

    private fun downloadBitmap(store: ConfigStore, url: String): Bitmap? {
        val response = try {
            ProxyHttp.getBytes(
                store = store,
                url = URL(url),
                headers = imageHeaders(),
                maxBytes = MAX_IMAGE_BYTES
            )
        } catch (t: Throwable) {
            ModuleLog.w(displayName, "module image request failed: ${t.javaClass.simpleName}")
            null
        } ?: return null
        if (response.code != 200) {
            ModuleLog.w(displayName, "module image http ${response.code} $url")
            return null
        }
        val bitmap = BitmapFactory.decodeByteArray(response.bytes, 0, response.bytes.size)
        if (bitmap == null) {
            ModuleLog.w(displayName, "module image decode failed $url")
        }
        return bitmap
    }

    private fun downloadBitmapHost(url: String): Bitmap? {
        var connection: HttpURLConnection? = null
        var cancellation: java.io.Closeable? = null
        return try {
            connection = URL(url).openConnection() as HttpURLConnection
            val activeConnection = connection
            cancellation = java.io.Closeable { activeConnection.disconnect() }
            TaskExecution.register(cancellation)
            connection.connectTimeout = 8000
            connection.readTimeout = 20000
            connection.setRequestProperty("Referer", WEB_REFERER)
            connection.setRequestProperty("User-Agent", WEB_UA)
            webCookie()?.let { connection.setRequestProperty("Cookie", it) }
            if (connection.responseCode !in 200..299) {
                ModuleLog.w(displayName, "host image http ${connection.responseCode} $url")
                null
            } else {
                val bytes = connection.inputStream.use { it.readBytes() }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        } catch (t: Throwable) {
            ModuleLog.w(displayName, "host image download failed: ${t.javaClass.simpleName}: ${t.message}")
            null
        } finally {
            cancellation?.let { TaskExecution.unregister(it) }
            try {
                connection?.disconnect()
            } catch (_: Throwable) {
            }
        }
    }

    private fun imageHeaders(): Map<String, String> {
        val headers = linkedMapOf(
            "Referer" to WEB_REFERER,
            "User-Agent" to WEB_UA,
            "Accept" to "image/avif,image/webp,image/apng,image/*,*/*;q=0.8"
        )
        webCookie()?.let { headers["Cookie"] = it }
        return headers
    }

    private fun webCookie(): String? {
        return try {
            CookieManager.getInstance().getCookie("https://www.pixiv.net")
        } catch (t: Throwable) {
            ModuleLog.d(displayName, "read web cookie failed: ${t.javaClass.simpleName}")
            null
        }
    }

    // ------------------------------------------------------------------
    // 文件写入（SAF）
    // ------------------------------------------------------------------

    private fun writeDocument(
        context: Context,
        treeUri: Uri,
        name: String,
        mime: String,
        bytes: ByteArray
    ): com.heihun.pixivplus.core.media.SavedFile {
        return com.heihun.pixivplus.core.media.OutputTransaction(context, treeUri.toString()).use { output ->
            val file = output.write(output.root, name, mime) { bytes.inputStream() }
            output.commit()
            file
        }
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private fun toast(activity: Activity, message: String) {
        try {
            activity.runOnUiThread {
                try {
                    Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
        }
    }
}

package com.heihun.pixivplus.core.media

import com.heihun.pixivplus.core.config.ConfigStore
import com.heihun.pixivplus.core.i18n.DownloadText as D
import com.heihun.pixivplus.core.net.ApiHooks
import com.heihun.pixivplus.core.net.ProxyHttp
import com.heihun.pixivplus.core.util.EntityReader
import com.heihun.pixivplus.core.Host
import org.json.JSONObject
import java.io.File
import java.net.URL

/** 原图地址只读取 original 字段，缺失时借用宿主登录态请求详情，不猜测缩略图路径。 */
object MediaRepository {
    fun info(store: ConfigStore, id: Long, entity: Any?): MediaInfo {
        val target = entity?.takeIf { OriginalSourceHostContract.forHost(Host.versionName, Host.versionCode)?.matches(it, id) == true }
        val author = target?.let { EntityReader.authorName(it) }
        val title = target?.let { EntityReader.title(it) }
        val authorId = target?.let { EntityReader.authorId(it) }
        if (!author.isNullOrBlank() && !title.isNullOrBlank() && authorId != null && authorId > 0) return MediaInfo(id, author, title, authorId)
        val illust = api(store, "/v1/illust/detail?illust_id=$id").getJSONObject("illust")
        val user = illust.optJSONObject("user")
        return MediaInfo(id, user?.optString("name"), illust.optString("title"), user?.optLong("id")?.takeIf { it > 0 })
    }

    fun originals(store: ConfigStore, id: Long, entity: Any?): List<OriginalImage> {
        OriginalSourceHostContract.forHost(Host.versionName, Host.versionCode)?.read(entity, id)?.let { return it }
        return MediaModels.originals(api(store, "/v1/illust/detail?illust_id=$id"))
    }

    fun ugoira(store: ConfigStore, id: Long): UgoiraMetadata =
        MediaModels.ugoira(api(store, "/v1/ugoira/metadata?illust_id=$id"))

    private fun api(store: ConfigStore, path: String): JSONObject {
        val token = ApiHooks.authorizationToken()
            ?: throw IllegalStateException(D.NO_PIXIV_SESSION())
        val response = ProxyHttp.get(store, URL("https://app-api.pixiv.net$path"), headers = mapOf(
            "Authorization" to token,
            "User-Agent" to "PixivAndroidApp/6.192.1 (Android 11; PixivPlus)",
            "App-OS" to "android", "App-OS-Version" to "11", "App-Version" to "6.192.1"
        )) ?: throw IllegalStateException(D.FETCH_IMAGE_FAILED())
        check(response.code == 200) { D.FETCH_IMAGE_HTTP(response.code) }
        return JSONObject(response.body)
    }

    /** 下载单个文件到本次任务的临时目录，限制单文件大小，避免无界内存占用。 */
    fun download(store: ConfigStore, url: String, destination: File, maxBytes: Int = 64 * 1024 * 1024) {
        com.heihun.pixivplus.core.task.TaskExecution.check()
        MediaModels.requireImageUrl(url)
        ProxyHttp.downloadFile(store, URL(url), destination, maxBytes.toLong()) { done, total ->
            // downloadFile 已将字节总量限制在 maxBytes (Int) 以内。
            if (total > 0) com.heihun.pixivplus.core.task.TaskExecution.progress(D.FILE_PROGRESS(destination.name, done, total), done.toInt(), total.toInt())
            else com.heihun.pixivplus.core.task.TaskExecution.progress(D.FILE_RECEIVED(destination.name, done))
        }
    }
}

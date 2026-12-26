package com.heihun.pixivplus.feature.translate

import android.app.Activity
import android.widget.ImageView
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.media.MediaModels
import com.heihun.pixivplus.core.util.ReflectUtil as R
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.util.WeakHashMap

internal data class MangaSource(val id: Long, val urls: List<String>, val index: Int) {
    val version get() = urls[index]

    companion object {
        private val bindings = WeakHashMap<ImageView, Pair<Any, Int>>()
        private val works = WeakHashMap<Any, MangaSource>()

        // Pixiv 6.192.1: DetailImageViewHolder.bind(Object), dc2.c / dc2.d.
        fun install(host: Host) {
            val holder = R.loadClass(host.classLoader,
                "jp.pxv.android.feature.illustviewer.detail.DetailImageViewHolder") ?: return
            val method = R.findMethod(holder, "bind", Any::class.java) ?: return
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val image = R.readField(param.thisObject, "imageView") as? ImageView ?: return
                    bindings.remove(image)
                    val item = param.args.firstOrNull() ?: return
                    val work = R.readField(item, "c") ?: return
                    val index = R.readField(item, "d") as? Int ?: return
                    bindings[image] = work to index
                }
            })
        }

        @Suppress("DEPRECATION")
        fun resolve(activity: Activity, image: ImageView): MangaSource? = runCatching {
            val (work, index) = if (activity.javaClass.name == ImageTranslation.FULLSCREEN) {
                (activity.intent.extras?.get("KEY_ILLUST") ?: return null) to (image.tag as? Int ?: return null)
            } else bindings[image] ?: return null
            val source = works.getOrPut(work) {
                val id = R.invoke(work, R.findMethod(work.javaClass, "getId")) as? Long ?: return null
                val count = R.readField(work, "pageCount") as? Int ?: return null
                if (id <= 0 || count !in 1..1000 || R.readField(work, "type") == "ugoira") return null
                val pages = R.readField(work, "metaPages") as? List<*>
                val urls = if (count == 1) {
                    listOf(R.readField(R.readField(work, "metaSinglePage"), "originalImageUrl") as? String ?: return null)
                } else {
                    if (pages?.size != count) return null
                    pages.map { R.readField(R.readField(it, "imageUrls"), "original") as? String ?: return null }
                }
                MangaSource(id, urls.map(MediaModels::requireImageUrl), 0)
            }
            if (index in source.urls.indices) source.copy(index = index) else null
        }.getOrNull()
    }
}

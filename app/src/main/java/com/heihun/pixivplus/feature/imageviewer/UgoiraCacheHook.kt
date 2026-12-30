package com.heihun.pixivplus.feature.imageviewer

import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.util.ReflectUtil as R
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import de.robv.android.xposed.XC_MethodHook
import com.heihun.pixivplus.feature.DiagnosticHookBridge as XposedBridge
import java.io.File

/** Intercept only the verified native background download; retain metadata, masks and UI callback. */
internal object UgoiraCacheHook {
    fun hook(loader: ClassLoader, contract: UgoiraHostContract) {
        val task = R.loadClass(loader, contract.downloadTask) ?: return
        XposedBridge.hookAllMethods(task, "doInBackground", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                run(param.thisObject) { disk, cache, id, url, count, duration, _ ->
                    val write = R.findMethod(cache.javaClass, "a", Long::class.javaPrimitiveType!!,
                        Int::class.javaPrimitiveType!!, ByteArray::class.java) ?: return@run
                    if (synchronized(cache) { disk.restore(id, url, count, duration) { index, bytes ->
                        write.isAccessible = true
                        write.invoke(cache, id, index, bytes)
                    } }) {
                        param.setObjectExtra("pixivplus.cacheHit", true)
                        param.result = true
                    }
                }
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                if (param.hasThrowable() || param.result != true || param.getObjectExtra("pixivplus.cacheHit") == true) return
                run(param.thisObject) { disk, cache, id, url, count, duration, directory ->
                    synchronized(cache) {
                        disk.save(id, url, count, duration) { index -> File(directory, "${id.toString().hashCode()}_$index") }
                    }
                }
            }
        })
    }

    private fun run(task: Any, block: (UgoiraDiskCache, Any, Long, String, Int, String, File) -> Unit) {
        val store = ConfigStoreRegistry.store
        if (!store.get(ConfigKeys.UGOIRA_CACHE)) return
        try {
            val cache = R.readField(task, "a") ?: return
            val directory = R.readField(cache, "c") as? File ?: return
            val id = R.readField(task, "b") as? Long ?: return
            val url = R.readField(task, "c") as? String ?: return
            val count = R.readField(task, "d") as? Int ?: return
            val root = File(directory.parentFile, "pixivplus-ugoira")
            block(UgoiraDiskCache(root), cache, id, url, count, store.get(ConfigKeys.UGOIRA_CACHE_MINUTES), directory)
        } catch (e: Exception) { ModuleLog.w("动图缓存", "cache unavailable; keeping native download path", e) }
    }
}

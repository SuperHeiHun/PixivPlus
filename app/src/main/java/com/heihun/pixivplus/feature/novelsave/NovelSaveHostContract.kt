package com.heihun.pixivplus.feature.novelsave

import com.heihun.pixivplus.core.util.ReflectUtil as R

/** Read the native reader's loaded model and exact content WebView, not an arbitrary child/ad. */
internal data class NovelSaveHostContract(val target: String, val binding: String,
    val bindingClass: String, val novelClass: String, val idField: String) {
    fun novelId(activity: Any): Long? {
        val targetId = R.readField(activity, target) as? Long ?: return null
        val loaded = R.readField(activity, "r")?.takeIf { it.javaClass.name == novelClass } ?: return null
        val loadedId = R.readField(loaded, idField) as? Long ?: return null
        return targetId.takeIf { it > 0 && it == loadedId }
    }

    fun content(activity: Any): Any? = R.readField(activity, binding)
        ?.takeIf { it.javaClass.name == bindingClass }?.let { R.readField(it, "v") }

    fun toolbar(activity: Any): Any? = R.readField(activity, binding)
        ?.takeIf { it.javaClass.name == bindingClass }?.let { R.readField(it, "k") }

    fun verify(loader: ClassLoader): Boolean = try {
        val activity = Class.forName(ACTIVITY, false, loader)
        fun field(owner: Class<*>, name: String, kind: String) = check(R.findField(owner, name)?.type?.name == kind)
        field(activity, target, "long")
        field(activity, "r", novelClass)
        field(activity, binding, bindingClass)
        field(Class.forName(bindingClass, false, loader), "v", "android.webkit.WebView")
        field(Class.forName(bindingClass, false, loader), "k", "com.google.android.material.appbar.MaterialToolbar")
        field(Class.forName(novelClass, false, loader), idField, "long")
        true
    } catch (_: Throwable) { false }

    companion object {
        const val ACTIVITY = "jp.pxv.android.feature.novelviewer.noveltext.NovelTextActivity"
        fun forHost(name: String, code: Long): NovelSaveHostContract? = when {
            name == "6.192.1" && code == 67458L -> NovelSaveHostContract("q", "p", "i13",
                "jp.pxv.android.domain.commonentity.PixivNovel", "id")
            name == "6.208.0" && code == 71335L -> NovelSaveHostContract("p", "o", "q73", "gm7", "a")
            else -> null
        }
    }
}

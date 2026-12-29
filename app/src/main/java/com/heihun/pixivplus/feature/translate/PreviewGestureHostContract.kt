package com.heihun.pixivplus.feature.translate

import com.heihun.pixivplus.core.util.ReflectUtil as R

/** Native listener owning the touched image; not a class selected by method-name similarity. */
internal data class PreviewGestureHostContract(val listener: String, val imageField: String) {
    fun verify(loader: ClassLoader): Boolean = runCatching {
        val type = Class.forName(listener, false, loader)
        val image = Class.forName("android.widget.ImageView", false, loader)
        check(type.interfaces.any { it.name == "android.view.View\$OnTouchListener" })
        check(image.isAssignableFrom(checkNotNull(R.findField(type, imageField)).type))
        val method = checkNotNull(R.findMethod(type, "onTouch",
            Class.forName("android.view.View", false, loader), Class.forName("android.view.MotionEvent", false, loader)))
        check(method.returnType == Boolean::class.javaPrimitiveType)
        true
    }.getOrDefault(false)

    fun owns(listener: Any, image: Any): Boolean = listener.javaClass.name == this.listener &&
        R.readField(listener, imageField) === image

    companion object {
        fun forHost(name: String, code: Long): PreviewGestureHostContract? = when {
            name == "6.192.1" && code == 67458L -> PreviewGestureHostContract("q17", "h")
            name == "6.208.0" && code == 71335L -> PreviewGestureHostContract("zh7", "h")
            else -> null
        }
    }
}

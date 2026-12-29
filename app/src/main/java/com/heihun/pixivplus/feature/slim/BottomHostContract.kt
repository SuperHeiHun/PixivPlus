package com.heihun.pixivplus.feature.slim

import com.heihun.pixivplus.core.util.ReflectUtil as R

/** MainActivity binding variants are shared with unrelated view layouts; check identity and tag. */
internal data class BottomHostContract(val activity: String, val binding: String, val bindingClass: String,
    val bottom: String, val variant: Int, val byteVariant: Boolean) {
    fun matches(owner: Any?, view: Any): Boolean {
        if (owner?.javaClass?.name != activity) return false
        val value = R.readField(owner, binding)?.takeIf { it.javaClass.name == bindingClass } ?: return false
        val tag = R.readField(value, "a")
        val expected: Any = if (byteVariant) variant.toByte() else variant
        return tag == expected && R.readField(value, bottom) === view
    }

    fun verify(loader: ClassLoader): Boolean = runCatching {
        val owner = Class.forName(activity, false, loader)
        val type = Class.forName(bindingClass, false, loader)
        check(R.findField(owner, binding)?.type == type)
        check(R.findField(type, bottom)?.type?.name == "android.view.View")
        check(R.findField(type, "a")?.type == if (byteVariant) Byte::class.javaPrimitiveType else Int::class.javaPrimitiveType)
        true
    }.getOrDefault(false)

    companion object {
        fun forHost(name: String, code: Long): BottomHostContract? = when {
            name == "6.192.1" && code == 67458L -> BottomHostContract("jp.pxv.android.MainActivity", "n", "nz2", "f", 6, false)
            name == "6.208.0" && code == 71335L -> BottomHostContract("jp.pxv.android.MainActivity", "m", "o33", "g", 2, true)
            else -> null
        }
    }
}

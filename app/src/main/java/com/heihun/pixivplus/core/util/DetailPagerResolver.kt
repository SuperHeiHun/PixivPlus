package com.heihun.pixivplus.core.util

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import com.heihun.pixivplus.adapt.HostVersionProfile
import com.heihun.pixivplus.core.Host

object DetailPagerResolver {

    private const val MAX_CONTEXT_DEPTH = 8

    private const val ADAPTER_FIELD = "D"

    private const val BINDING_FIELD = "E"

    private const val ADAPTER_ITEM_METHOD = "d"

    fun activityOf(context: Context?): Activity? {
        var current = context
        var depth = 0
        while (current is ContextWrapper && depth < MAX_CONTEXT_DEPTH) {
            if (current is Activity) return current
            val base = current.baseContext
            if (base === current) return null
            current = base
            depth++
        }
        return null
    }

    fun currentIndex(activity: Any?): Int? {
        val profile = HostVersionProfile.forHost(Host.versionName, Host.versionCode) ?: return null
        val base = ReflectUtil.loadClass(activity?.javaClass?.classLoader, profile.detailBase) ?: return null
        if (!base.isInstance(activity)) return null
        val binding = ReflectUtil.readField(activity, BINDING_FIELD) ?: return null
        val pager = ReflectUtil.readField(binding, profile.detailPagerField) ?: return null
        val pagerType = ReflectUtil.loadClass(pager.javaClass.classLoader, "androidx.viewpager.widget.ViewPager") ?: return null
        if (!pagerType.isInstance(pager)) return null
        val method = ReflectUtil.findMethod(pager.javaClass, "getCurrentItem") ?: return null
        return ReflectUtil.invoke(pager, method) as? Int
    }

    fun currentIllustId(activity: Any?): Long? {
        val illust = currentItem(activity) ?: return null
        val idMethod = ReflectUtil.findMethod(illust.javaClass, "getId") ?: return null
        return ReflectUtil.invoke(illust, idMethod) as? Long
    }

    fun itemAt(activity: Any?, index: Int): Any? {
        val profile = HostVersionProfile.forHost(Host.versionName, Host.versionCode) ?: return null
        val base = ReflectUtil.loadClass(activity?.javaClass?.classLoader, profile.detailBase) ?: return null
        if (!base.isInstance(activity) || index < 0) return null
        val adapter = ReflectUtil.readField(activity, ADAPTER_FIELD) ?: return null
        val method = ReflectUtil.findMethod(
            adapter.javaClass,
            ADAPTER_ITEM_METHOD,
            Int::class.javaPrimitiveType ?: return null
        ) ?: return null
        return ReflectUtil.invoke(adapter, method, index)
    }

    fun currentItem(activity: Any?): Any? {
        val index = currentIndex(activity) ?: return null
        return itemAt(activity, index)
    }

    fun isCurrentWork(activity: Any?, id: Long): Boolean {
        val current = currentIllustId(activity) ?: return true
        return current == id
    }
}

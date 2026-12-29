package com.heihun.pixivplus.core.util

import com.heihun.pixivplus.adapt.HostVersionProfile

/** Shared exact caption/model declarations; never fall back to an unbound view or global snapshot. */
internal data class DetailContentHostContract(val profile: HostVersionProfile, val idField: String) {
    fun workId(entity: Any?): Long? = entity?.takeIf {
        it.javaClass.name in setOf(profile.caption.illustClass, profile.copyId.novelClass)
    }?.let { ReflectUtil.readField(it, idField) as? Long }?.takeIf { it > 0 }

    fun captionEntity(view: Any): Any? = ReflectUtil.readField(view, profile.caption.entity)
        ?.takeIf { workId(it) != null }
    fun captionText(view: Any): Any? = ReflectUtil.readField(ReflectUtil.readField(view, profile.caption.binding), profile.caption.text)
    fun matches(view: Any, expectedId: Long?): Boolean = expectedId != null && expectedId > 0 &&
        workId(captionEntity(view)) == expectedId

    fun verify(loader: ClassLoader): Boolean = try {
        val view = Class.forName(CAPTION, false, loader)
        val entity = checkNotNull(ReflectUtil.findField(view, profile.caption.entity)).type
        check(entity.name == if (profile.caption.renderHasTranslationFlag) "wo7" else "t67")
        for (name in listOf(profile.caption.illustClass, profile.copyId.novelClass)) {
            val type = Class.forName(name, false, loader)
            check(entity.isAssignableFrom(type))
            check(ReflectUtil.findField(type, idField)?.type == Long::class.javaPrimitiveType)
        }
        val parameters = if (profile.caption.renderHasTranslationFlag)
            arrayOf(String::class.java, Boolean::class.javaPrimitiveType!!) else arrayOf(String::class.java)
        check(ReflectUtil.findMethod(view, profile.caption.render, *parameters)?.returnType == Void.TYPE)
        val binding = checkNotNull(ReflectUtil.findField(view, profile.caption.binding)).type
        check(ReflectUtil.findField(binding, profile.caption.text)?.type?.name == "android.view.View")
        true
    } catch (_: Throwable) { false }

    companion object {
        const val CAPTION = "jp.pxv.android.feature.component.androidview.DetailCaptionAndTagsView"
        fun forHost(name: String, code: Long): DetailContentHostContract? =
            HostVersionProfile.forHost(name, code)?.let { DetailContentHostContract(it,
                if (it.caption.renderHasTranslationFlag) "a" else "id") }
    }
}

/** Identity as well as ID: a newly bound document must not receive an older async result. */
internal class DetailContentTarget(val entity: Any, val id: Long) {
    fun matches(current: Any?, currentId: Long?): Boolean = id > 0 && current === entity && currentId == id
}

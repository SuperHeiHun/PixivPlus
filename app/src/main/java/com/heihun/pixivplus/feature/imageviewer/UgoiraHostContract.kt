package com.heihun.pixivplus.feature.imageviewer

import com.heihun.pixivplus.core.util.ReflectUtil as R
import java.lang.reflect.Modifier

/** APK-specific animation contracts, verified from the local holder/task/renderer/pager bodies. */
internal data class UgoiraHostContract(
    val renderer: String, val byteState: Boolean, val downloadTask: String,
    val model: String, val modelEntity: String, val previewCallback: String,
    val previewMethod: String, val previewHolder: String, val previewModel: String,
    val pager: String, val page: String, val zoom: String, val closeListener: String,
    val closeVariant: Int, val illust: String, val meta: String,
    val width: String, val height: String, val singlePage: String, val pageCount: String,
    val copyMethod: String, val copyMask: Int, val copyUser: String,
) {
    fun verify(loader: ClassLoader): Boolean = try {
        val holder = "jp.pxv.android.feature.illustviewer.detail.DetailUgoiraViewHolder"
        val view = "jp.pxv.android.feature.illustviewer.detail.UgoiraView"
        fun type(name: String) = Class.forName(name, false, loader)
        fun field(owner: String, name: String, expected: String) =
            check(R.findField(type(owner), name)?.type?.name == expected)
        field(renderer, "a", if (byteState) "byte" else "int")
        field(renderer, "f", view)
        field(view, "e", renderer)
        field(model, modelEntity, illust)
        field(previewCallback, previewHolder, holder)
        field(previewCallback, previewModel, model)
        if (!byteState) field(previewCallback, "a", "int")
        for (name in listOf(width, height, pageCount)) field(illust, name, "int")
        field(illust, singlePage, meta)
        check(type(previewCallback).declaredMethods.single { it.name == previewMethod }.let {
            it.parameterCount == 5 && it.returnType == Boolean::class.javaPrimitiveType
        })
        checkNotNull(R.findMethod(type(downloadTask), "doInBackground", Array<Any>::class.java))
        // Preflight before installing any animation hook; static zoom is independent.
        for (name in listOf(pager, page, zoom, closeListener, meta)) type(name)
        true
    } catch (_: Throwable) { false }

    fun state(target: Any): Int? = when (val value = R.readField(target, "a")) {
        is Byte -> if (byteState) value.toInt() else null
        is Int -> if (!byteState) value else null
        else -> null
    }

    fun setState(target: Any, value: Int) {
        require(value in 1..4)
        val field = checkNotNull(R.findField(target.javaClass, "a")).apply { isAccessible = true }
        if (byteState) {
            check(field.type == Byte::class.javaPrimitiveType)
            field.setByte(target, value.toByte())
        } else {
            check(field.type == Int::class.javaPrimitiveType)
            field.setInt(target, value)
        }
    }

    fun copyForPreview(entity: Any, url: String, loader: ClassLoader): Any {
        check(entity.javaClass.name == illust)
        val parameters = if (byteState) listOf(illust, copyUser, "java.util.List", "boolean", "int")
            else listOf(illust, copyUser, "boolean", "int")
        val helper = entity.javaClass.declaredMethods.single {
            it.name == copyMethod && Modifier.isStatic(it.modifiers) &&
                it.returnType == entity.javaClass && it.parameterTypes.map(Class<*>::getName) == parameters
        }.apply { isAccessible = true }
        val copy = checkNotNull(if (byteState) helper.invoke(null, entity, null, null, false, copyMask)
            else helper.invoke(null, entity, null, false, copyMask))
        check(copy !== entity)
        val metadata = Class.forName(meta, false, loader).getConstructor(String::class.java).newInstance(url)
        checkNotNull(R.findField(copy.javaClass, singlePage)).apply { isAccessible = true }.set(copy, metadata)
        checkNotNull(R.findField(copy.javaClass, pageCount)).apply { isAccessible = true }.setInt(copy, 1)
        return copy
    }

    companion object {
        private const val ENTITY = "jp.pxv.android.domain.commonentity."
        private val legacy = UgoiraHostContract("wba", false, "sba", "kc2", "c", "jc2", "e", "c", "b",
            "r94", "s35", "q17", "r63", 25, ENTITY + "PixivIllust", ENTITY + "PixivMetaPageUrl",
            "width", "height", "metaSinglePage", "pageCount", "a", 72, ENTITY + "PixivUser")
        private val current = UgoiraHostContract("n1b", true, "j1b", "oh2", "d", "nh2", "d", "b", "a",
            "wf4", "ad5", "zh7", "x64", 3, "bk7", "ul7", "s", "t", "u", "l", "f", 88, "oo7")

        fun forHost(name: String, code: Long): UgoiraHostContract? = when {
            name == "6.192.1" && code == 67458L -> legacy
            name == "6.208.0" && code == 71335L -> current
            else -> null
        }
    }
}

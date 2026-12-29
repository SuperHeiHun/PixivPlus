package com.heihun.pixivplus.core.util

import android.content.Context
import android.content.DialogInterface
import java.lang.reflect.Method

/** Exact event/builder/listener contracts from the two supported APKs, not shape matching. */
internal data class WorkPopupHostContract(
    val subscriber: String, val event: String, val workBase: String, val context: String,
    val builder: String, val params: String, val dialog: String,
    val listener: String, val byteVariant: Boolean,
    val illust: String, val novel: String, val typeField: String,
) {
    data class Anchors(val event: Method, val create: Method)

    fun resolve(loader: ClassLoader): Anchors? = try {
        fun type(name: String) = Class.forName(name, false, loader)
        fun field(owner: String, name: String, expected: Class<*>) {
            check(ReflectUtil.findField(type(owner), name)?.type == expected)
        }
        field(event, "a", type(workBase))
        field(subscriber, "a", type(context))
        check(Context::class.java.isAssignableFrom(type(context)))
        field(builder, "a", type(params))
        field(params, "p", Array<CharSequence>::class.java)
        field(params, "r", DialogInterface.OnClickListener::class.java)
        field(listener, "a", if (byteVariant) Byte::class.javaPrimitiveType!! else Int::class.javaPrimitiveType!!)
        field(listener, "b", Any::class.java)
        field(listener, "c", Any::class.java)
        field(listener, "d", java.io.Serializable::class.java)
        check(DialogInterface.OnClickListener::class.java.isAssignableFrom(type(listener)))
        check(type(workBase).isAssignableFrom(type(illust)) && type(workBase).isAssignableFrom(type(novel)))
        field(illust, typeField, String::class.java)
        val onEvent = checkNotNull(ReflectUtil.findMethod(type(subscriber), "onEvent", type(event)))
        val create = checkNotNull(ReflectUtil.findMethod(type(builder), "create"))
        check(onEvent.returnType == Void.TYPE && create.returnType == type(dialog))
        Anchors(onEvent, create)
    } catch (_: Throwable) { null }

    fun accepts(entity: Any?): Boolean = entity != null && entity.javaClass.name in setOf(illust, novel)
    fun isIllust(entity: Any): Boolean = entity.javaClass.name == illust
    fun isUgoira(entity: Any): Boolean = isIllust(entity) && ReflectUtil.readField(entity, typeField) == "ugoira"

    fun matchesListener(callback: Any, owner: Any, sourceEvent: Any, entity: Any): Boolean {
        if (callback.javaClass.name != listener || !accepts(entity) || owner.javaClass.name != subscriber ||
            sourceEvent.javaClass.name != event) return false
        val variant = ReflectUtil.readField(callback, "a")
        if (if (byteVariant) variant !is Byte || variant.toInt() != 1 else variant !is Int || variant != 1) return false
        return ReflectUtil.readField(callback, "b") === sourceEvent &&
            ReflectUtil.readField(callback, "c") === owner && ReflectUtil.readField(callback, "d") === entity &&
            ReflectUtil.readField(sourceEvent, "a") === entity
    }

    companion object {
        private const val ENTITY = "jp.pxv.android.domain.commonentity."
        private val legacy = WorkPopupHostContract("gx8", "hx8", "t67", "hk1", "nf", "jf", "of", "y", false,
            ENTITY + "PixivIllust", ENTITY + "PixivNovel", "type")
        private val current = WorkPopupHostContract("ij9", "jj9", "wo7", "dp1", "af", "we", "bf", "x", true,
            "bk7", "gm7", "r")

        fun forHost(name: String, code: Long): WorkPopupHostContract? = when {
            name == "6.192.1" && code == 67458L -> legacy
            name == "6.208.0" && code == 71335L -> current
            else -> null
        }
    }
}

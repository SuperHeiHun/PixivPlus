package com.heihun.pixivplus.feature.filter

import com.heihun.pixivplus.core.net.FilterWork
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.util.EntityReader
import com.heihun.pixivplus.core.util.ReflectUtil

internal object FilterEntityReader {
    fun work(entity: Any?): FilterWork? {
        val contract = FilterHostContract.forHost(Host.versionName, Host.versionCode) ?: return null
        if (entity == null || entity.javaClass.name != contract.illustClass) return null
        if (contract.illustClass == "bk7") return currentWork(entity, contract)
        val id = getter(entity, "getId") as? Long ?: return null
        if (id <= 0) return null
        val tags = (getter(entity, "getTags") as? List<*>).orEmpty().mapNotNull { tag ->
            if (tag == null) return@mapNotNull null
            val name = getter(tag, "getName") as? String ?: return@mapNotNull null
            name to ((getter(tag, "getTranslatedName") as? String)
                ?: ReflectUtil.readField(tag, "translatedName") as? String)
        }
        return FilterWork(id, EntityReader.title(entity), EntityReader.caption(entity),
            getter(entity, "getDescription") as? String, EntityReader.authorId(entity),
            EntityReader.authorName(entity), EntityReader.authorAccount(entity), tags,
            (ReflectUtil.readField(entity, "totalView") as? Number)?.toLong(),
            (ReflectUtil.readField(entity, "totalBookmarks") as? Number)?.toLong())
    }

    /** New model has no semantic getters for tags/author/metrics; read its verified fields only. */
    internal fun currentWork(entity: Any, contract: FilterHostContract): FilterWork? {
        if (entity.javaClass.name != contract.illustClass) return null
        val id = ReflectUtil.readField(entity, "a") as? Long ?: return null
        if (id <= 0) return null
        val user = ReflectUtil.readField(entity, "d")?.takeIf { it.javaClass.name == contract.userClass }
        val tags = (ReflectUtil.readField(entity, "e") as? List<*>).orEmpty().mapNotNull { tag ->
            if (tag == null || tag.javaClass.name != contract.tagClass) return@mapNotNull null
            val name = ReflectUtil.readField(tag, "a") as? String ?: return@mapNotNull null
            name to (ReflectUtil.readField(tag, "b") as? String)
        }
        return FilterWork(id, ReflectUtil.readField(entity, "b") as? String,
            ReflectUtil.readField(entity, "f") as? String, null,
            ReflectUtil.readField(user, "a") as? Long, ReflectUtil.readField(user, "b") as? String,
            ReflectUtil.readField(user, "c") as? String, tags,
            (ReflectUtil.readField(entity, "h") as? Int)?.toLong(),
            (ReflectUtil.readField(entity, "i") as? Int)?.toLong())
    }

    private fun getter(value: Any, name: String) = ReflectUtil.invoke(value, ReflectUtil.findMethod(value.javaClass, name))
}

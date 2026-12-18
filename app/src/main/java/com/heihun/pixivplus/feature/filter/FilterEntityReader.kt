package com.heihun.pixivplus.feature.filter

import com.heihun.pixivplus.core.net.FilterWork
import com.heihun.pixivplus.core.util.EntityReader
import com.heihun.pixivplus.core.util.ReflectUtil

internal object FilterEntityReader {
    fun work(entity: Any?): FilterWork? {
        if (entity == null || entity.javaClass.name != "jp.pxv.android.domain.commonentity.PixivIllust") return null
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

    private fun getter(value: Any, name: String) = ReflectUtil.invoke(value, ReflectUtil.findMethod(value.javaClass, name))
}

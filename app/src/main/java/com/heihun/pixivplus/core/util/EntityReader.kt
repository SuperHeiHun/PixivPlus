package com.heihun.pixivplus.core.util

import com.heihun.pixivplus.adapt.HostEntityFields
import com.heihun.pixivplus.core.Host

object EntityReader {

    private fun field(target: Any, name: String): Any? {
        val mapped = HostEntityFields.field(Host.versionName, Host.versionCode, target.javaClass.name, name)
        return ReflectUtil.readField(target, mapped ?: name)
    }

    private fun value(target: Any, getter: String): Any? {
        val semantic = getter.removePrefix("get").replaceFirstChar { it.lowercaseChar() }
        val mapped = HostEntityFields.field(Host.versionName, Host.versionCode, target.javaClass.name, semantic)
        return if (mapped != null) ReflectUtil.readField(target, mapped)
        else ReflectUtil.invoke(target, ReflectUtil.findMethod(target.javaClass, getter))
    }

    data class AuthorInfo(
        val id: Long?,
        val name: String?,
        val account: String?,
        val avatarUrl: String?
    )

    fun title(entity: Any): String? {
        return string(entity, "getTitle")
    }

    fun type(entity: Any, fallback: String): String {
        val raw = field(entity, "type") as? String ?: return fallback
        return when (raw.lowercase()) {
            "manga" -> "MANGA"
            "novel" -> "NOVEL"
            "illust", "ugoira" -> "ILLUST"
            else -> fallback
        }
    }

    fun user(entity: Any): Any? {
        return value(entity, "getUser")
    }

    fun authorName(entity: Any): String? {
        val user = user(entity) ?: return null
        return (field(user, "name") as? String)?.ifEmpty { null }
    }

    fun authorAccount(entity: Any): String? {
        val user = user(entity) ?: return null
        return (field(user, "account") as? String)?.ifEmpty { null }
    }

    fun authorId(entity: Any): Long? {
        val user = user(entity) ?: return null
        return field(user, "id") as? Long
    }

    fun authorInfo(entity: Any): AuthorInfo? {
        val user = user(entity) ?: return null
        val id = field(user, "id") as? Long
        val name = (field(user, "name") as? String)?.ifEmpty { null }
        val account = (field(user, "account") as? String)?.ifEmpty { null }
        val avatar = avatar(user)
        if (id == null && name == null && avatar == null) return null
        return AuthorInfo(id = id, name = name, account = account, avatarUrl = avatar)
    }

    private fun avatar(user: Any): String? {
        val urls = field(user, "profileImageUrls") ?: return null
        return stringValue(urls, "getMedium")
    }

    fun caption(entity: Any): String? {
        return (field(entity, "caption") as? String)?.ifEmpty { null }
    }

    fun pageCount(entity: Any): Int {
        return field(entity, "pageCount") as? Int ?: 0
    }

    fun width(entity: Any): Int {
        return field(entity, "width") as? Int ?: 0
    }

    fun height(entity: Any): Int {
        return field(entity, "height") as? Int ?: 0
    }

    fun totalView(entity: Any): Int {
        return int(entity, "getTotalView")
    }

    fun totalBookmarks(entity: Any): Int {
        return int(entity, "getTotalBookmarks")
    }

    fun totalComments(entity: Any): Int {
        return int(entity, "getTotalComments")
    }

    fun isBookmarked(entity: Any): Boolean? {
        return value(entity, "getIsBookmarked") as? Boolean
    }

    private fun int(entity: Any, getter: String): Int {
        return value(entity, getter) as? Int ?: 0
    }

    fun originalUrl(entity: Any): String? {
        return singlePage(entity)
    }

    fun pageImages(entity: Any): List<PageImage> {
        val pages = field(entity, "metaPages") as? List<*> ?: return emptyList()
        val result = ArrayList<PageImage>()
        for (page in pages) {
            if (page == null) continue
            val urls = value(page, "getImageUrls") ?: continue
            val original = stringValue(urls, "getOriginal")
            val large = stringValue(urls, "getLarge")
            val medium = stringValue(urls, "getMedium")
            if (original == null && large == null && medium == null) continue
            result.add(PageImage(original = original, large = large, medium = medium, width = 0, height = 0))
        }
        return result
    }

    private fun stringValue(target: Any, getter: String): String? {
        return (value(target, getter) as? String)?.ifEmpty { null }
    }

    fun tags(entity: Any): List<String> {
        val list = value(entity, "getTags") as? List<*>
            ?: return emptyList()
        val names = ArrayList<String>()
        for (tag in list) {
            if (tag == null) continue
            val name = string(tag, "getName") ?: continue
            names.add(name)
        }
        return names
    }

    fun thumbnail(entity: Any): String? {
        val urls = value(entity, "getImageUrls")
        if (urls != null) {
            for (getter in listOf("getMedium", "getSquareMedium", "getLarge")) {
                val value = value(urls, getter) as? String
                if (!value.isNullOrEmpty()) return value
            }
        }
        val metaPages = field(entity, "metaPages") as? List<*> ?: return singlePage(entity)
        for (page in metaPages) {
            if (page == null) continue
            val pageUrls = value(page, "getImageUrls") ?: continue
            for (getter in listOf("getMedium", "getOriginal", "getLarge")) {
                val value = value(pageUrls, getter) as? String
                if (!value.isNullOrEmpty()) return value
            }
        }
        return singlePage(entity)
    }

    private fun singlePage(entity: Any): String? {
        val singlePage = field(entity, "metaSinglePage") ?: return null
        return stringValue(singlePage, "getOriginalImageUrl")
    }

    private fun string(entity: Any, getter: String): String? {
        val value = value(entity, getter) as? String ?: return null
        return value.ifEmpty { null }
    }
}

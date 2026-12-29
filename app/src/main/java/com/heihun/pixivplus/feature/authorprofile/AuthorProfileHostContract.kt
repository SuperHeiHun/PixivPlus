package com.heihun.pixivplus.feature.authorprofile

import com.heihun.pixivplus.core.util.ReflectUtil

/** Exact local APK contracts; copying a user must preserve every non-comment field. */
internal data class AuthorProfileHostContract(
    val bindingGetter: String,
    val adapter: String,
    val headerHolder: String,
    val userClass: String,
    val userFields: List<String>,
    val userParameters: List<String>,
    val bioUpdater: String,
    val bioVariantType: String
) {
    val idField: String get() = userFields[0]
    val commentField: String get() = userFields[3]

    fun isBioVariant(value: Any?): Boolean = when (bioVariantType) {
        "int" -> value is Int && value == 1
        "byte" -> value is Byte && value.toInt() == 1
        else -> false
    }

    fun matchesUserConstructor(parameters: List<String>): Boolean = parameters == userParameters

    fun copyUserWithComment(user: Any, comment: String): Any? {
        if (user.javaClass.name != userClass) return null
        return try {
            val constructor = user.javaClass.declaredConstructors.singleOrNull {
                matchesUserConstructor(it.parameterTypes.map { type -> type.name })
            } ?: return null
            val arguments = userFields.mapIndexed { index, name ->
                val field = ReflectUtil.findField(user.javaClass, name) ?: return null
                // Check even the replaced field, so changed declarations fail closed.
                if (field.type.name != userParameters[index]) return null
                field.isAccessible = true
                if (index == 3) comment else field.get(user)
            }
            constructor.isAccessible = true
            constructor.newInstance(*arguments.toTypedArray())
        } catch (_: ReflectiveOperationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    companion object {
        private val strings = List(3) { "java.lang.String" }
        private val tail = listOf("boolean", "java.lang.Boolean", "boolean", "java.util.List")
        private val legacy = AuthorProfileHostContract("l", "tia", "cja",
            "jp.pxv.android.domain.commonentity.PixivUser",
            listOf("id", "name", "account", "comment", "profileImageUrls", "isFollowed",
                "isAccessBlockingUser", "isAcceptRequest", "restrictionAttributes"),
            listOf("long") + strings + "jp.pxv.android.domain.commonentity.PixivProfileImageUrls" + tail,
            "qn9", "int")
        private val current = AuthorProfileHostContract("m", "c9b", "l9b", "oo7",
            listOf("a", "b", "c", "d", "e", "f", "g", "h", "i", "j"),
            listOf("long") + strings + "fn7" + tail + "long", "h8a", "byte")

        fun forHost(name: String, code: Long): AuthorProfileHostContract? = when {
            name == "6.192.1" && code == 67458L -> legacy
            name == "6.208.0" && code == 71335L -> current
            else -> null
        }
    }
}

package com.heihun.pixivplus.feature.pawchive

import com.heihun.pixivplus.core.util.ReflectUtil as R
import com.heihun.pixivplus.adapt.HostVersionProfile

/** Profile target and loaded user are independent: never reuse a previous author's payload. */
internal data class PawchiveHostContract(val target: String, val adapter: String?, val userClass: String,
    val id: String, val name: String, val comment: String) {
    fun userId(user: Any?): Long? = user?.takeIf { it.javaClass.name == userClass }
        ?.let { R.readField(it, id) as? Long }?.takeIf { it > 0 }
    fun userName(user: Any): String? = if (userId(user) != null) R.readField(user, name) as? String else null
    fun userComment(user: Any): String? = if (userId(user) != null) R.readField(user, comment) as? String else null

    fun currentUser(activity: Any): Any? {
        val user = if (adapter != null) {
            val list = R.readField(activity, "o")?.takeIf { it.javaClass.name == adapter } ?: return null
            R.readField(list, "u")
        } else {
            val model = R.invoke(activity, R.findMethod(activity.javaClass, "m")) ?: return null
            val flow = R.readField(R.readField(model, "v"), "a") ?: return null
            val state = R.invoke(flow, R.findMethod(flow.javaClass, "getValue")) ?: return null
            R.readField(state, "a")
        }
        return user?.takeIf { userId(it) != null && userId(it) == R.readField(activity, target) }
    }

    fun verify(loader: ClassLoader, profile: HostVersionProfile): Boolean = try {
        fun type(name: String) = Class.forName(name, false, loader)
        fun field(owner: Class<*>, name: String, expected: String): Class<*> {
            val actual = checkNotNull(R.findField(owner, name)).type
            check(actual.name == expected)
            return actual
        }
        val activity = type("jp.pxv.android.feature.userprofile.activity.UserProfileActivity")
        field(activity, target, "long")
        if (adapter != null) field(field(activity, "o", adapter), "u", userClass)
        field(type(userClass), id, "long")
        field(type(userClass), name, "java.lang.String")
        field(type(userClass), comment, "java.lang.String")
        val fragment = type(profile.copyId.fragment)
        field(fragment, profile.copyId.illustField, profile.caption.illustClass)
        val binding = checkNotNull(R.findField(fragment, "I")).type
        field(binding, profile.copyId.toolbarField,
            if (adapter != null) "com.google.android.material.appbar.MaterialToolbar" else "android.view.ViewGroup")
        check(R.findMethod(fragment, profile.copyId.refreshMethod)?.returnType == Void.TYPE)
        val caption = type("jp.pxv.android.feature.component.androidview.DetailCaptionAndTagsView")
        field(caption, profile.caption.entity, if (adapter != null) "wo7" else "t67")
        val captionBinding = checkNotNull(R.findField(caption, profile.caption.binding)).type
        field(captionBinding, profile.caption.text, "android.view.View")
        true
    } catch (_: Throwable) { false }

    companion object {
        fun forHost(name: String, code: Long): PawchiveHostContract? = when {
            name == "6.192.1" && code == 67458L -> PawchiveHostContract("s", null,
                "jp.pxv.android.domain.commonentity.PixivUser", "id", "name", "comment")
            name == "6.208.0" && code == 71335L -> PawchiveHostContract("r", "c9b", "oo7", "a", "b", "d")
            else -> null
        }
    }
}

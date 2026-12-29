package com.heihun.pixivplus.feature.ads

import com.heihun.pixivplus.core.util.ReflectUtil as R
import java.lang.reflect.Modifier

/** These are DEX method names, not JADX's Kotlin getter aliases. */
internal data class AdModelHostContract(val model: String, val getters: Map<String, String>) {
    fun verify(type: Class<*>): Boolean = type.name == model && getters.all { (method, field) ->
        R.findField(type, field)?.type == String::class.java && R.findMethod(type, method)?.let {
            it.parameterCount == 0 && it.returnType == String::class.java && !Modifier.isStatic(it.modifiers)
        } == true
    }

    companion object {
        fun forHost(name: String, code: Long): AdModelHostContract? = when {
            name == "6.192.1" && code == 67458L || name == "6.208.0" && code == 71335L ->
                AdModelHostContract("jp.pxv.android.data.advertisement.remote.dto.SelfServeAdvertisementApiModel",
                    mapOf("a" to "adImageUrl", "d" to "clickUrl"))
            else -> null
        }
    }
}

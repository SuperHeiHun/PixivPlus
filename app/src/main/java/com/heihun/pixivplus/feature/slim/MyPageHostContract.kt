package com.heihun.pixivplus.feature.slim

import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Exact local-DEX contracts. Mixed utility classes must not be located by similarity alone. */
internal data class MyPageHostContract(
    val owner: String,
    val root: Call,
    val row: Call,
    val premium: Call,
    val userGetter: String,
    val buttonOwner: String,
    val button: Call,
    val contentOwner: String,
    val contentField: String,
    val uploadAction: String,
    val uploadVariant: Int,
    val variantType: String
) {
    data class Call(val name: String, val parameters: List<String>) {
        fun matches(method: Method): Boolean = accepts(method.name, method.parameterTypes.map { it.name },
            method.returnType.name, Modifier.isStatic(method.modifiers))

        fun accepts(actualName: String, actualParameters: List<String>, result: String, static: Boolean): Boolean =
            actualName == name && actualParameters == parameters && result == "void" && static
    }

    companion object {
        private fun contract(owner: String, root: String, row: String, premium: String, modifier: String,
            state: String, action: String, scroll: String, composer: String, callback: String, content: String,
            getter: String, buttonOwner: String, buttonParameters: List<String>, contentOwner: String,
            contentField: String, uploadAction: String, uploadVariant: Int, variantType: String) = MyPageHostContract(
            owner, Call(root, listOf(modifier, state, action, scroll, composer, "int")),
            Call(row, listOf(modifier, "java.lang.Integer", "java.lang.String", callback, content, composer, "int", "int")),
            Call(premium, listOf(modifier, state, callback, composer, "int")), getter,
            buttonOwner, Call("a", buttonParameters), contentOwner, contentField, uploadAction, uploadVariant, variantType
        )

        private val legacy = contract("qw1", "g", "h", "j", "jl5", "hu5", "hk3", "jb8", "yl3", "fk3", "xk3",
            "getUser", "mq0", listOf("fk3", "jl5", "boolean", "bu8", "cq0", "hl0", "nq0", "wo5", "xk3", "yl3", "int", "int"),
            "c22", "g", "f3", 20, "int")
        private val current = contract("l3a", "e", "f", "h", "dt5", "ea6", "yp3", "wv8", "lr3", "wp3", "tg1",
            "g0", "aq8", listOf("wp3", "dt5", "boolean", "bp8", "zu0", "sp0", "i31", "uw5", "oq3", "lr3", "int", "int"),
            "qt3", "e", "w66", 9, "byte")

        fun forHost(name: String, code: Long): MyPageHostContract? = when {
            name == "6.192.1" && code == 67458L -> legacy
            name == "6.208.0" && code == 71335L -> current
            else -> null
        }
    }
}

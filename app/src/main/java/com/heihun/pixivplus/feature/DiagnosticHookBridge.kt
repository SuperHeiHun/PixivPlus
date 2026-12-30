package com.heihun.pixivplus.feature

import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Member
import java.lang.reflect.Method

/** Registration adapter. Delegates use the same param and priority; framework exception semantics are preserved. */
internal object DiagnosticHookBridge {
    fun findAndHookMethod(type: Class<*>, name: String, vararg parametersAndCallback: Any?): XC_MethodHook.Unhook {
        if (!HookDiagnostics.active) return XposedHelpers.findAndHookMethod(type, name, *parametersAndCallback)
        val callback = parametersAndCallback.last() as XC_MethodHook
        val types = parametersAndCallback.dropLast(1).toTypedArray()
        return hookMethod(XposedHelpers.findMethodExact(type, name, *types), callback)
    }

    fun hookMethod(member: Member, callback: XC_MethodHook): XC_MethodHook.Unhook {
        val owner = HookDiagnostics.owner()
        return try {
            XposedBridge.hookMethod(member, wrap(owner, callback)).also { HookDiagnostics.registered(owner, member) }
        } catch (t: Throwable) {
            HookDiagnostics.trace(owner, "register $member", t)
            throw t
        }
    }

    fun hookAllMethods(type: Class<*>, name: String, callback: XC_MethodHook): Set<XC_MethodHook.Unhook> =
        if (!HookDiagnostics.active) XposedBridge.hookAllMethods(type, name, callback)
        else type.declaredMethods.filter { it.name == name }.map { hookMethod(it, callback) }.toSet().also {
            if (it.isEmpty()) HookDiagnostics.warning("No declared method matched ${type.name}.$name")
        }

    fun hookAllConstructors(type: Class<*>, callback: XC_MethodHook): Set<XC_MethodHook.Unhook> =
        if (!HookDiagnostics.active) XposedBridge.hookAllConstructors(type, callback)
        else type.declaredConstructors.map { hookMethod(it, callback) }.toSet()

    fun invokeOriginalMethod(member: Member, target: Any?, args: Array<out Any?>?): Any? =
        XposedBridge.invokeOriginalMethod(member, target, args)

    private fun callbackMethod(type: Class<*>, name: String): Method {
        var current: Class<*>? = type
        while (current != null) {
            try {
                return current.getDeclaredMethod(name, XC_MethodHook.MethodHookParam::class.java).apply { isAccessible = true }
            } catch (_: NoSuchMethodException) { current = current.superclass }
        }
        error("Missing XC_MethodHook callback: $name")
    }

    private fun wrap(owner: String?, callback: XC_MethodHook): XC_MethodHook {
        if (!HookDiagnostics.active || owner == null) return callback
        val before = callbackMethod(callback.javaClass, "beforeHookedMethod")
        val after = callbackMethod(callback.javaClass, "afterHookedMethod")
        fun dispatch(method: Method, param: XC_MethodHook.MethodHookParam) {
            HookDiagnostics.scope(owner) {
                try { method.invoke(callback, param) } catch (e: InvocationTargetException) {
                    val cause = e.targetException
                    HookDiagnostics.trace(owner, "${method.name}: ${param.method}", cause)
                    throw cause
                } catch (t: Throwable) {
                    HookDiagnostics.trace(owner, "callback dispatch: ${param.method}", t)
                    throw t
                }
            }
        }
        return object : XC_MethodHook(callback.priority) {
            override fun beforeHookedMethod(param: MethodHookParam) = dispatch(before, param)
            override fun afterHookedMethod(param: MethodHookParam) = dispatch(after, param)
        }
    }
}

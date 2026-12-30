package com.heihun.pixivplus.feature

import android.util.Log
import com.heihun.pixivplus.core.Host
import java.lang.reflect.Member
import java.util.ArrayDeque

/** Explicit installation results and independent, bounded error storage. No log-text heuristics. */
internal object HookDiagnostics {
    enum class Result { NOT_ATTEMPTED, RUNNING, SUCCESS, PARTIAL, FAILED }
    data class Failure(val at: Long, val source: String, val stack: String, val occurrences: Int = 1)
    data class State(
        val attempted: Boolean = false,
        val result: Result = Result.NOT_ATTEMPTED,
        val reason: String = "",
        val completed: Boolean = false,
        val methods: List<String> = emptyList(),
        val dependencies: List<String> = emptyList(),
        val errors: List<Failure> = emptyList(),
        val warnings: List<String> = emptyList()
    )
    private class Record {
        var attempted = false
        var result = Result.NOT_ATTEMPTED
        var completed = false
        var reason = ""
        val methods = linkedSetOf<String>()
        val dependencies = linkedSetOf<String>()
        val errors = ArrayDeque<Failure>()
        val warnings = linkedSetOf<String>()
    }
    private val lock = Any()
    private val records = linkedMapOf<String, Record>()
    private val ownersByTag = linkedMapOf<String, MutableSet<String>>()
    private val current = ThreadLocal<String?>()
    val active: Boolean get() = Host.versionName == "6.208.0" && Host.versionCode == 71335L
    fun owner(): String? = if (active) current.get() else null

    fun reset(features: List<FeatureModule>) = synchronized(lock) {
        records.clear()
        ownersByTag.clear()
        features.forEach {
            records[it.id] = Record()
            ownersByTag.getOrPut(it.displayName) { linkedSetOf() }.add(it.id)
        }
        // Only exact, explicitly owned helper tags. Never infer ownership from error text.
        mapOf("IdJump" to "id_jump", "AppProxyFeature" to "app_proxy",
            "AppProxyOkhttp" to "app_proxy", "DetailFilter" to "filter", "AuthorPreview" to "filter",
            "PreviewHold" to "translate", "动图缓存" to "image_viewer").forEach { (tag, id) ->
            ownersByTag.getOrPut(tag) { linkedSetOf() }.add(id)
        }
    }

    fun <T> scope(id: String?, block: () -> T): T {
        if (!active || id == null) return block()
        val previous = current.get()
        current.set(id)
        return try { block() } finally {
            if (previous == null) current.remove() else current.set(previous)
        }
    }

    fun <T> callback(id: String?, source: String, block: () -> T): T = scope(id) {
        try { block() } catch (t: Throwable) {
            trace(id, source, t)
            throw t
        }
    }

    fun begin(id: String) = synchronized(lock) {
        if (active) records.getOrPut(id) { Record() }.apply {
            attempted = true
            result = Result.RUNNING
        }
    }

    /** Called by the feature only after its intended installation path has completed. */
    fun installed(service: String = "") {
        val id = owner() ?: return
        synchronized(lock) {
            records.getOrPut(id) { Record() }.apply {
                completed = true
                reason = service
            }
        }
    }

    fun finish(id: String, threw: Boolean = false) = synchronized(lock) {
        if (!active) return@synchronized
        records.getOrPut(id) { Record() }.apply {
            result = when {
                threw -> Result.FAILED
                !completed -> if (methods.isNotEmpty()) Result.PARTIAL else Result.FAILED
                errors.isNotEmpty() || warnings.isNotEmpty() -> if (methods.isNotEmpty() || reason.isNotEmpty()) Result.PARTIAL else Result.FAILED
                methods.isEmpty() && reason.isEmpty() && dependencies.isEmpty() -> Result.FAILED
                else -> Result.SUCCESS
            }
            if (!completed && reason.isEmpty()) reason = "Installation exited before the feature reported completion; inspect prerequisites and stage logs."
        }
    }

    fun registered(id: String?, member: Member) {
        if (!active || id == null) return
        synchronized(lock) {
            val record = records.getOrPut(id) { Record() }
            if (record.methods.size < 512) record.methods.add(member.toString().take(2048))
        }
    }

    fun warning(message: String) {
        observe("W", "HookDiagnostics", message, null)
    }

    fun missing(reason: String) {
        val id = owner() ?: return
        synchronized(lock) { records.getOrPut(id) { Record() }.reason = reason.take(2048) }
        warning(reason)
    }

    fun requireHooks(label: String, block: () -> Unit) {
        val id = owner()
        val before = id?.let { snapshot(it).methods.size } ?: 0
        block()
        if (id != null && snapshot(id).methods.size <= before) warning("No hook registration confirmed for required component: $label")
    }

    fun trace(id: String?, source: String, error: Throwable) {
        if (!active || id == null) return
        val stack = Log.getStackTraceString(error).take(16384)
        val key = source.take(256)
        synchronized(lock) {
            val errors = records.getOrPut(id) { Record() }.errors
            val old = errors.firstOrNull { it.stack == stack }
            if (old != null) {
                errors.remove(old)
                errors.addLast(old.copy(occurrences = if (old.occurrences == Int.MAX_VALUE) Int.MAX_VALUE else old.occurrences + 1))
            } else {
                if (errors.size >= 100) errors.removeFirst()
                errors.addLast(Failure(System.currentTimeMillis(), key, stack))
            }
        }
    }

    fun observe(level: String, tag: String, message: String, error: Throwable?) {
        if (!active || (level != "W" && level != "E")) return
        val ids = owner()?.let { listOf(it) }
            ?: synchronized(lock) { ownersByTag[tag]?.toList().orEmpty() }
        ids.forEach { id ->
            if (error != null) trace(id, tag, error)
            else synchronized(lock) {
                val warnings = records.getOrPut(id) { Record() }.warnings
                if (warnings.size >= 32) warnings.remove(warnings.first())
                warnings.add("$level/$tag: ${message.take(1024)}")
            }
        }
    }

    fun dependency(id: String) {
        val consumer = owner() ?: return
        if (consumer != id) synchronized(lock) { records.getOrPut(consumer) { Record() }.dependencies.add(id) }
    }

    fun <T> component(id: String, tag: String, block: () -> T): T {
        if (!active) return block()
        dependency(id)
        synchronized(lock) { ownersByTag.getOrPut(tag) { linkedSetOf() }.add(id) }
        val first = synchronized(lock) { records[id]?.let { !it.attempted || it.result == Result.FAILED } ?: true }
        if (!first) return scope(id, block)
        begin(id)
        var threw = false
        return try { scope(id, block) } catch (t: Throwable) {
            threw = true
            trace(id, "installation", t)
            throw t
        } finally { finish(id, threw) }
    }

    fun snapshot(id: String): State = synchronized(lock) {
        val r = records[id] ?: return@synchronized State()
        State(r.attempted, r.result, r.reason, r.completed, r.methods.toList(), r.dependencies.toList(),
            r.errors.toList(), r.warnings.toList())
    }

    fun tree(id: String): Map<String, State> {
        val result = linkedMapOf<String, State>()
        fun visit(key: String) {
            if (key in result) return
            val state = snapshot(key)
            result[key] = state
            state.dependencies.forEach(::visit)
        }
        visit(id)
        return result
    }
}

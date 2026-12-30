package com.heihun.pixivplus.feature

import android.os.SystemClock
import android.util.Log
import com.heihun.pixivplus.core.log.ModuleLog

/** Bounded, process-local lifecycle evidence; a returned hook method is not proof of a working hook. */
internal object FeatureDiagnostics {
    enum class Stage { INIT, HOOK, RUNTIME, CONFIG, LANGUAGE }
    enum class Outcome { RUNNING, RETURNED, WARNING, ERROR, THREW }
    data class Call(
        val stage: Stage,
        val at: Long,
        val elapsedMs: Long = 0,
        val outcome: Outcome = Outcome.RUNNING,
        val warnings: Int = 0,
        val errors: Int = 0,
        val logs: List<String> = emptyList(),
        val exception: String? = null
    )
    private val records = LinkedHashMap<String, MutableMap<Stage, Call>>()

    @Synchronized fun reset(features: List<FeatureModule>) {
        records.clear()
        features.forEach { records[it.id] = linkedMapOf() }
    }

    @Synchronized fun snapshot(id: String): List<Call> = records[id]?.values?.toList().orEmpty()

    @Synchronized private fun put(id: String, call: Call) {
        records.getOrPut(id) { linkedMapOf() }[call.stage] = call
    }

    fun run(feature: FeatureModule, stage: Stage, block: () -> Unit): Boolean {
        if (com.heihun.pixivplus.core.Host.versionName != "6.208.0" ||
            com.heihun.pixivplus.core.Host.versionCode != 71335L) {
            return try { block(); true } catch (t: Throwable) {
                ModuleLog.e("FeatureRegistry", "${feature.id} $stage failed", t)
                false
            }
        }
        val at = System.currentTimeMillis()
        if (stage == Stage.HOOK && HookDiagnostics.snapshot(feature.id).attempted) return true
        val start = SystemClock.elapsedRealtime()
        put(feature.id, Call(stage, at))
        val logs = java.util.ArrayDeque<String>()
        var warnings = 0
        var errors = 0
        var exception: String? = null
        if (stage == Stage.HOOK) HookDiagnostics.begin(feature.id)
        try {
            HookDiagnostics.scope(feature.id) {
                ModuleLog.capture({ level, line ->
                    if (level == "W") warnings++
                    if (level == "E") errors++
                    if (logs.size >= 32) logs.removeFirst()
                    logs.addLast(line.take(2048))
                }, block)
            }
        } catch (t: Throwable) {
            exception = Log.getStackTraceString(t).take(8192)
            HookDiagnostics.trace(feature.id, stage.name, t)
            ModuleLog.e("FeatureRegistry", "${feature.id} $stage failed", t)
        }
        if (stage == Stage.HOOK) HookDiagnostics.finish(feature.id, exception != null)
        put(feature.id, Call(stage, at, SystemClock.elapsedRealtime() - start, when {
            exception != null -> Outcome.THREW
            errors > 0 -> Outcome.ERROR
            warnings > 0 -> Outcome.WARNING
            else -> Outcome.RETURNED
        }, warnings, errors, logs.toList(), exception))
        return exception == null
    }
}

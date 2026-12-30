package com.heihun.pixivplus.ui.panel

import com.heihun.pixivplus.core.Runtime
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.i18n.PanelText as P
import com.heihun.pixivplus.feature.ConfigurableFeature
import com.heihun.pixivplus.feature.FeatureDiagnostics
import com.heihun.pixivplus.feature.FeatureModule
import com.heihun.pixivplus.feature.HookDiagnostics

/** Presentation uses explicit state and registration evidence, never searches log message keywords. */
internal object FeatureDiagnosticReport {
    data class Item(val feature: FeatureModule, val severity: Int, val rank: Int, val status: String)

    fun enabled(feature: FeatureModule): Boolean = try {
        (feature as? ConfigurableFeature)?.diagnosticConfig()?.second
            ?: if (feature.id == "app_proxy") Runtime.configOrNull()?.get(ConfigKeys.APP_PROXY_ENABLED) == true else true
    } catch (_: Throwable) { false }

    fun pending(feature: FeatureModule, tree: Map<String, HookDiagnostics.State>): List<String> = buildList {
        tree.filterKeys { it != feature.id }.forEach { (id, state) ->
            if (state.result == HookDiagnostics.Result.NOT_ATTEMPTED || state.result == HookDiagnostics.Result.RUNNING) add(id)
        }
        if (feature.id in setOf("history", "history_bridge") && Runtime.historyDaoOrNull() == null) add(P.DATABASE_STATUS())
    }

    fun item(feature: FeatureModule): Item {
        val tree = HookDiagnostics.tree(feature.id)
        val state = tree.getValue(feature.id)
        val errors = tree.values.flatMap { it.errors }.distinctBy { it.stack }.size
        val initFailed = FeatureDiagnostics.snapshot(feature.id).any {
            it.stage == FeatureDiagnostics.Stage.INIT && it.outcome == FeatureDiagnostics.Outcome.THREW
        }
        val labels = mutableListOf<String>()
        var rank = 0
        var severity = 0
        fun add(text: String, priority: Int, level: Int) {
            labels.add(text)
            rank = maxOf(rank, priority)
            severity = maxOf(severity, level)
        }
        if (!feature.isAvailable) add(P.INJECTION_UNSUPPORTED(), 30, 1)
        if (!feature.isTargetProcess) add(P.INJECTION_WRONG_PROCESS(), 20, 0)
        if (initFailed || state.result == HookDiagnostics.Result.FAILED) add(P.INJECTION_FAILED(), 100, 2)
        if (tree.any { it.key != feature.id && it.value.result == HookDiagnostics.Result.FAILED }) add(P.INJECTION_DEPENDENCY_FAILED(), 90, 2)
        if (errors > 0) add(P.INJECTION_ERRORS(errors), 80, 2)
        if (tree.values.any { it.result == HookDiagnostics.Result.PARTIAL }) add(P.INJECTION_PARTIAL(), 70, 1)
        if (tree.values.any { it.warnings.isNotEmpty() }) add(P.INJECTION_WARNING(), 60, 1)
        if (pending(feature, tree).isNotEmpty()) add(P.INJECTION_PREPARATION(), 50, 1)
        if (state.result == HookDiagnostics.Result.RUNNING) add(P.INJECTION_RUNNING(), 40, 0)
        else if (!state.attempted && !initFailed && enabled(feature) && feature.isAvailable && feature.isTargetProcess) {
            add(P.INJECTION_NOT_ATTEMPTED(), 40, 1)
        }
        if (!enabled(feature)) labels.add(P.INJECTION_OFF())
        if (labels.isEmpty()) labels.add(if (state.result == HookDiagnostics.Result.SUCCESS) P.INJECTION_HEALTHY() else P.INJECTION_NOT_ATTEMPTED())
        return Item(feature, severity, rank, labels.joinToString(" / "))
    }

    fun details(feature: FeatureModule): String = buildString {
        val tree = HookDiagnostics.tree(feature.id)
        val state = tree.getValue(feature.id)
        append("\nisInitialized: ${state.attempted}\nisInitializationSuccessful: ${state.result == HookDiagnostics.Result.SUCCESS}")
        append("\ndependenciesReady: ${tree.filterKeys { it != feature.id }.values.all { it.result == HookDiagnostics.Result.SUCCESS }}")
        append("\nisEnabled: ${enabled(feature)}\nisAvailable: ${feature.isAvailable}\nisTargetProcess: ${feature.isTargetProcess}")
        append("\nisPreparationRequired: ${pending(feature, tree).isNotEmpty()}")
        append("\n${P.INJECTION_PREPARATION()}: ${pending(feature, tree).joinToString().ifEmpty { "-" }}")
        append("\n${P.INJECTION_RESTART_HINT()}")
        tree.forEach { (id, node) ->
            append("\n\n[$id]\nresult: ${node.result}\ncompletionReported: ${node.completed}")
            append("\nreason: ${node.reason.ifEmpty { "-" }}\ndependencies: ${node.dependencies.joinToString().ifEmpty { "-" }}")
            append("\nregisteredMethods (retained <= 512): ${node.methods.size}\n${node.methods.joinToString("\n")}")
            append("\n${P.INJECTION_WARNINGS()}: ${node.warnings.size}\n${node.warnings.joinToString("\n")}")
            append("\nerrors: ${node.errors.size}")
            node.errors.forEach { error ->
                append("\n\n${com.heihun.pixivplus.core.i18n.I18n.dateTime(error.at)} / ${error.source} / occurrences=${error.occurrences}\n${error.stack}")
            }
        }
    }
}

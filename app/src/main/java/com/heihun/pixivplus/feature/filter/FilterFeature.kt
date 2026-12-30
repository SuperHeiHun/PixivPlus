package com.heihun.pixivplus.feature.filter

import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.net.ApiHooks
import com.heihun.pixivplus.core.net.FilterRules
import com.heihun.pixivplus.core.net.PayloadProcessor
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.feature.ConfigurableFeature

class FilterFeature : ConfigurableFeature("filter", "本地过滤", ConfigKeys.FILTER_ENABLED) {

    override fun hook(host: Host) {
        com.heihun.pixivplus.feature.HookDiagnostics.requireHooks("Author preview") { AuthorPreview.install(host) }
        com.heihun.pixivplus.feature.HookDiagnostics.requireHooks("Detail filter") { DetailFilterController.install(host) }
        if (!isEnabled(ConfigStoreRegistry.store)) {
            ModuleLog.i(displayName, "disabled by config, hooks skipped")
            com.heihun.pixivplus.feature.HookDiagnostics.installed("Filtering disabled; page guards installed for later configuration changes")
            return
        }
        reloadRules()
        ApiHooks.ensureInstalled(host)
        ModuleLog.i(displayName, "active: ${PayloadProcessor.rules.describe()}")
        com.heihun.pixivplus.feature.HookDiagnostics.installed("Payload rules configured")
    }

    override fun onConfigChanged(host: Host) {
        if (!isEnabled(ConfigStoreRegistry.store)) AuthorPreview.clear()
        reloadRules()
        DetailFilterController.rulesChanged()
        ModuleLog.i(displayName, "rules updated: ${PayloadProcessor.rules.describe()}")
    }

    override fun onRuntimeReady(host: Host) { com.heihun.pixivplus.core.db.AuthorProfiles.flush() }

    override fun onLanguageChanged(host: Host) { DetailFilterController.rulesChanged(force = true) }

    private fun reloadRules() {
        val store = ConfigStoreRegistry.store
        if (!isEnabled(store)) {
            PayloadProcessor.rules = FilterRules.EMPTY
            PayloadProcessor.searchAutoPagingEnabled = false
            return
        }
        PayloadProcessor.rules = FilterRules(
            keywords = FilterRules.parse(store.get(ConfigKeys.FILTER_KEYWORDS)),
            tags = FilterRules.parse(store.get(ConfigKeys.FILTER_TAGS)),
            authors = FilterRules.parse(store.get(ConfigKeys.FILTER_AUTHORS)),
            caseSensitive = store.get(ConfigKeys.FILTER_CASE_SENSITIVE),
            minimumViews = store.get(ConfigKeys.FILTER_MIN_VIEWS).toLongOrNull() ?: 0L,
            minimumBookmarks = store.get(ConfigKeys.FILTER_MIN_BOOKMARKS).toLongOrNull() ?: 0L,
            metricsSearchOnly = store.get(ConfigKeys.FILTER_METRICS_SEARCH_ONLY)
        )
        PayloadProcessor.searchAutoPagingEnabled = store.get(ConfigKeys.FILTER_SEARCH_AUTO_PAGING)
        com.heihun.pixivplus.core.net.SearchSupplementRateLimiter.intervalMillis =
            com.heihun.pixivplus.core.net.SearchSupplementRate.intervalMillis(
                store.get(ConfigKeys.FILTER_SEARCH_RATE_VALUE), store.get(ConfigKeys.FILTER_SEARCH_RATE_UNIT))
    }
}

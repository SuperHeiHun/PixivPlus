package com.heihun.pixivplus.feature

import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.config.ConfigManager
import com.heihun.pixivplus.core.log.ModuleLog

object FeatureRegistry {

    private val features = ArrayList<FeatureModule>()
    private val watchedKeys = ArrayList<com.heihun.pixivplus.core.config.ConfigKey<*>>()

    fun installAll(host: Host, config: ConfigManager) {
        features.clear()
        watchedKeys.clear()
        com.heihun.pixivplus.core.task.TaskNavigation.install(host)
        com.heihun.pixivplus.ui.AuthorBlacklistActivity.install(host)

        features.add(com.heihun.pixivplus.feature.ads.AdsFeature())
        features.add(com.heihun.pixivplus.feature.filter.FilterFeature())
        features.add(com.heihun.pixivplus.feature.blockmenu.DetailMenuFeature())
        features.add(com.heihun.pixivplus.feature.history.HistoryFeature())
        features.add(com.heihun.pixivplus.feature.history.BrowsingHistoryBridgeFeature())
        features.add(com.heihun.pixivplus.feature.premium.PremiumFeature())
        features.add(com.heihun.pixivplus.feature.caption.CaptionFixFeature())
        features.add(com.heihun.pixivplus.feature.caption.CaptionLinksFeature())
        features.add(com.heihun.pixivplus.feature.caption.CaptionCollapseFeature())
        features.add(com.heihun.pixivplus.feature.proxy.AppProxyFeature())
        features.add(com.heihun.pixivplus.feature.novelsave.NovelSaveFeature())
        features.add(com.heihun.pixivplus.feature.illustsave.IllustSaveFeature())
        features.add(com.heihun.pixivplus.feature.translate.TranslationFeature())
        features.add(com.heihun.pixivplus.feature.drawer.DrawerSlimFeature())
        features.add(com.heihun.pixivplus.feature.slim.BottomSlimFeature())
        features.add(com.heihun.pixivplus.feature.slim.MyPageSlimFeature())
        features.add(com.heihun.pixivplus.feature.confirm.InteractionConfirmFeature())
        features.add(com.heihun.pixivplus.feature.reconnect.NetworkReconnectFeature())
        features.add(com.heihun.pixivplus.feature.link.LinkNavigationFeature())
        features.add(com.heihun.pixivplus.feature.navigation.IdJumpFeature())
        features.add(com.heihun.pixivplus.feature.pawchive.PawchiveSearchFeature())
        features.add(com.heihun.pixivplus.feature.badge.IllustBadgeFeature())
        features.add(com.heihun.pixivplus.feature.copyid.CopyIdFeature())
        features.add(com.heihun.pixivplus.feature.authorprofile.AuthorProfileLinksFeature())
        features.add(com.heihun.pixivplus.feature.imageviewer.ImageViewerFeature())
        features.add(com.heihun.pixivplus.feature.menuorder.MenuOrderFeature())

        for (feature in features) {
            try {
                feature.init(host)
                feature.hook(host)
            } catch (t: Throwable) {
                ModuleLog.e("FeatureRegistry", "${feature.id} failed", t)
            }
        }

        watchedKeys.add(ConfigKeys.HISTORY_ENABLED)
        watchedKeys.add(ConfigKeys.HISTORY_BRIDGE_ENABLED)
        watchedKeys.add(ConfigKeys.FILTER_ENABLED)
        watchedKeys.add(ConfigKeys.PREMIUM_OVERRIDE)
        watchedKeys.add(ConfigKeys.ADS_REMOVAL)
        watchedKeys.add(ConfigKeys.CAPTION_FIX)
        watchedKeys.add(ConfigKeys.CAPTION_LINKS_ENABLED)
        watchedKeys.add(ConfigKeys.AUTHOR_PROFILE_ENABLED)
        watchedKeys.add(ConfigKeys.IMAGE_ZOOM_ENABLED)
        watchedKeys.add(ConfigKeys.IMAGE_ZOOM_MAX)
        watchedKeys.add(ConfigKeys.UGOIRA_ZOOM_ENABLED)
        watchedKeys.add(ConfigKeys.UGOIRA_AUTO_ENABLED)
        watchedKeys.add(ConfigKeys.UGOIRA_AUTO_WIFI)
        watchedKeys.add(ConfigKeys.UGOIRA_AUTO_MOBILE)
        watchedKeys.add(ConfigKeys.UGOIRA_PRELOAD)
        watchedKeys.add(ConfigKeys.CAPTION_COLLAPSE_ENABLED)
        watchedKeys.add(ConfigKeys.CAPTION_COLLAPSE_POSITION)
        watchedKeys.add(ConfigKeys.CAPTION_COLLAPSE_LINES)
        watchedKeys.add(ConfigKeys.EXTERNAL_LINK_CONFIRM_ENABLED)
        watchedKeys.add(ConfigKeys.PAWCHIVE_SEARCH_ENABLED)
        watchedKeys.add(ConfigKeys.ILLUST_BADGE_ENABLED)
        watchedKeys.add(ConfigKeys.ILLUST_BADGE_POSITION)
        watchedKeys.add(ConfigKeys.COPY_ID_ENABLED)
        watchedKeys.add(ConfigKeys.MENU_ORDER_ENABLED)
        watchedKeys.add(ConfigKeys.MENU_ORDER_ILLUST)
        watchedKeys.add(ConfigKeys.MENU_ORDER_NOVEL)
        watchedKeys.add(ConfigKeys.MENU_ORDER_AUTHOR)
        watchedKeys.add(ConfigKeys.FILTER_KEYWORDS)
        watchedKeys.add(ConfigKeys.FILTER_TAGS)
        watchedKeys.add(ConfigKeys.FILTER_AUTHORS)
        watchedKeys.add(ConfigKeys.FILTER_CASE_SENSITIVE)
        watchedKeys.add(ConfigKeys.FILTER_MIN_VIEWS)
        watchedKeys.add(ConfigKeys.FILTER_MIN_BOOKMARKS)
        watchedKeys.add(ConfigKeys.FILTER_METRICS_SEARCH_ONLY)
        watchedKeys.add(ConfigKeys.FILTER_SEARCH_AUTO_PAGING)
        watchedKeys.add(ConfigKeys.FILTER_SEARCH_RATE_VALUE)
        watchedKeys.add(ConfigKeys.FILTER_SEARCH_RATE_UNIT)
        watchedKeys.add(ConfigKeys.PROXY_MODE)
        watchedKeys.add(ConfigKeys.PROXY_HOST)
        watchedKeys.add(ConfigKeys.PROXY_PORT)
        watchedKeys.add(ConfigKeys.PROXY_USERNAME)
        watchedKeys.add(ConfigKeys.PROXY_PASSWORD)
        watchedKeys.add(ConfigKeys.APP_PROXY_ENABLED)
        watchedKeys.add(ConfigKeys.NOVEL_SAVE_ENABLED)
        watchedKeys.add(ConfigKeys.ILLUST_SAVE_ENABLED)
        watchedKeys.add(ConfigKeys.TASK_NOTIFICATIONS_ENABLED)
        watchedKeys.add(ConfigKeys.TASK_LIST_ENABLED)
        watchedKeys.add(ConfigKeys.TASK_HISTORY_ENABLED)
        watchedKeys.add(ConfigKeys.TRANSLATE_ENABLED)
        watchedKeys.add(ConfigKeys.IMAGE_TRANSLATE_ENABLED)
        watchedKeys.add(ConfigKeys.IMAGE_TRANSLATE_HOLD)
        watchedKeys.add(ConfigKeys.IMAGE_TRANSLATE_MENU)
        watchedKeys.add(ConfigKeys.TRANSLATE_TARGET)
        watchedKeys.add(ConfigKeys.DRAWER_SLIM_ENABLED)
        watchedKeys.add(ConfigKeys.DRAWER_SLIM_ITEMS)
        watchedKeys.add(ConfigKeys.BOTTOM_SLIM_ENABLED)
        watchedKeys.add(ConfigKeys.BOTTOM_SLIM_ITEMS)
        watchedKeys.add(ConfigKeys.MY_PAGE_SLIM_ENABLED)
        watchedKeys.add(ConfigKeys.MY_PAGE_SLIM_ITEMS)
        watchedKeys.add(ConfigKeys.INTERACTION_CONFIRM_ENABLED)
        for (action in com.heihun.pixivplus.feature.confirm.InteractionAction.entries) watchedKeys.add(action.configKey)

        for (key in watchedKeys) {
            config.addListener(key) { value ->
                if (key.name == ConfigKeys.TASK_NOTIFICATIONS_ENABLED.name) com.heihun.pixivplus.core.task.TaskManager.refreshNotifications()
                ModuleLog.i("FeatureRegistry", "config ${key.name} changed -> $value")
                for (feature in features) {
                    try {
                        feature.onConfigChanged(host)
                    } catch (t: Throwable) {
                        ModuleLog.e("FeatureRegistry", "${feature.id} onConfigChanged failed", t)
                    }
                }
            }
        }
        com.heihun.pixivplus.core.i18n.I18n.addListener {
            com.heihun.pixivplus.core.task.TaskManager.refreshNotifications()
            for (feature in features) try {
                feature.onLanguageChanged(host)
            } catch (t: Throwable) {
                ModuleLog.e("FeatureRegistry", "${feature.id} language refresh failed", t)
            }
        }
    }

    fun features(): List<FeatureModule> = features

    fun notifyRuntimeReady(host: Host) {
        for (feature in features) {
            try {
                feature.onRuntimeReady(host)
            } catch (t: Throwable) {
                ModuleLog.e("FeatureRegistry", "${feature.id} onRuntimeReady failed", t)
            }
        }
    }
}

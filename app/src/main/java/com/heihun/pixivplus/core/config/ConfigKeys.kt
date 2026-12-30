package com.heihun.pixivplus.core.config

import com.heihun.pixivplus.core.navigation.IdJumpPolicy

class ConfigKey<T>(
    val name: String,
    val defaultValue: T,
    val encode: (T) -> String,
    val decode: (String) -> T
)

internal object FilterThreshold {
    fun normalize(value: String): String = value.trim().toLongOrNull()?.takeIf { it >= 0L }?.toString() ?: "0"
}

object ConfigKeys {

    /** 仅控制模块界面，不改变宿主配置或翻译目标语言。 */
    val UI_LANGUAGE = ConfigKey("ui_language", "system", { it }, { it })

    val HISTORY_ENABLED = ConfigKey("history_enabled", true, { it.toString() }, { it.toBoolean() })

    val HISTORY_BRIDGE_ENABLED = ConfigKey("history_bridge_enabled", true, { it.toString() }, { it.toBoolean() })

    val FILTER_ENABLED = ConfigKey("filter_enabled", true, { it.toString() }, { it.toBoolean() })

    val PREMIUM_OVERRIDE = ConfigKey("premium_override", true, { it.toString() }, { it.toBoolean() })

    val ADS_REMOVAL = ConfigKey("ads_removal", true, { it.toString() }, { it.toBoolean() })

    val CAPTION_FIX = ConfigKey("caption_fix", true, { it.toString() }, { it.toBoolean() })
    val CAPTION_LINKS_ENABLED = ConfigKey("caption_links_enabled", true, { it.toString() }, { it.toBoolean() })
    val AUTHOR_PROFILE_ENABLED = ConfigKey("author_profile_enabled", true, { it.toString() }, { it.toBoolean() })
    val IMAGE_ZOOM_ENABLED = ConfigKey("image_zoom_enabled", false, { it.toString() }, { it.toBoolean() })
    val IMAGE_ZOOM_MAX = ConfigKey("image_zoom_max", "5.0", { it },
        com.heihun.pixivplus.feature.imageviewer.ImageViewerPolicy::normalize)
    val UGOIRA_ZOOM_ENABLED = ConfigKey("ugoira_zoom_enabled", true, { it.toString() }, { it.toBoolean() })
    val UGOIRA_AUTO_ENABLED = ConfigKey("ugoira_auto_enabled", false, { it.toString() }, { it.toBoolean() })
    val UGOIRA_AUTO_WIFI = ConfigKey("ugoira_auto_wifi", false, { it.toString() }, { it.toBoolean() })
    val UGOIRA_AUTO_MOBILE = ConfigKey("ugoira_auto_mobile", false, { it.toString() }, { it.toBoolean() })
    val UGOIRA_PRELOAD = ConfigKey("ugoira_preload", false, { it.toString() }, { it.toBoolean() })
    val UGOIRA_CACHE = ConfigKey("ugoira_cache", false, { it.toString() }, { it.toBoolean() })
    val UGOIRA_CACHE_MINUTES = ConfigKey("ugoira_cache_minutes", "30",
        com.heihun.pixivplus.feature.imageviewer.UgoiraDiskCache::minutes,
        com.heihun.pixivplus.feature.imageviewer.UgoiraDiskCache::minutes)
    val CAPTION_COLLAPSE_ENABLED = ConfigKey("caption_collapse_enabled", false, { it.toString() }, { it.toBoolean() })
    val CAPTION_COLLAPSE_LINES = ConfigKey("caption_collapse_lines", CaptionPreviewLines.DEFAULT.toString(),
        CaptionPreviewLines::normalize, CaptionPreviewLines::normalize)
    val CAPTION_COLLAPSE_POSITION = ConfigKey("caption_collapse_position", "bottom",
        { if (it == "top") "top" else "bottom" }, { if (it == "top") "top" else "bottom" })
    val EXTERNAL_LINK_CONFIRM_ENABLED = ConfigKey("external_link_confirm_enabled", false, { it.toString() }, { it.toBoolean() })
    val PAWCHIVE_SEARCH_ENABLED = ConfigKey("pawchive_search_enabled", false, { it.toString() }, { it.toBoolean() })
    val ILLUST_BADGE_ENABLED = ConfigKey("illust_badge_enabled", false, { it.toString() }, { it.toBoolean() })
    val ILLUST_BADGE_POSITION = ConfigKey("illust_badge_position", "top",
        { if (it == "bottom") "bottom" else "top" }, { if (it == "bottom") "bottom" else "top" })
    val COPY_ID_ENABLED = ConfigKey("copy_id_enabled", false, { it.toString() }, { it.toBoolean() })
    val MENU_ORDER_ENABLED = ConfigKey("menu_order_enabled", false, { it.toString() }, { it.toBoolean() })
    val MENU_ORDER_ILLUST = ConfigKey("menu_order_illust", "", { it }, { it })
    val MENU_ORDER_NOVEL = ConfigKey("menu_order_novel", "", { it }, { it })
    val MENU_ORDER_AUTHOR = ConfigKey("menu_order_author", "", { it }, { it })

    /** ID 跳转上次选择的类型，随常规设置保存与备份；非法值回退作者。 */
    val ID_JUMP_TYPE = ConfigKey("id_jump_type", IdJumpPolicy.Type.AUTHOR.key,
        IdJumpPolicy::normalizeType, IdJumpPolicy::normalizeType)

    val INTERACTION_CONFIRM_ENABLED = ConfigKey("interaction_confirm_enabled", false, { it.toString() }, { it.toBoolean() })
    val CONFIRM_BOOKMARK_ADD = ConfigKey("confirm_bookmark_add", false, { it.toString() }, { it.toBoolean() })
    val CONFIRM_BOOKMARK_REMOVE = ConfigKey("confirm_bookmark_remove", false, { it.toString() }, { it.toBoolean() })
    val CONFIRM_WATCHLIST_ADD = ConfigKey("confirm_watchlist_add", false, { it.toString() }, { it.toBoolean() })
    val CONFIRM_WATCHLIST_REMOVE = ConfigKey("confirm_watchlist_remove", false, { it.toString() }, { it.toBoolean() })
    val CONFIRM_FOLLOW_ADD = ConfigKey("confirm_follow_add", false, { it.toString() }, { it.toBoolean() })
    val CONFIRM_FOLLOW_REMOVE = ConfigKey("confirm_follow_remove", false, { it.toString() }, { it.toBoolean() })

    val PROXY_MODE = ConfigKey("proxy_mode", "system", { it }, { it })

    val PROXY_HOST = ConfigKey("proxy_host", "", { it }, { it })

    val PROXY_PORT = ConfigKey("proxy_port", "7890", { it }, { it })

    val PROXY_USERNAME = ConfigKey("proxy_username", "", { it }, { it })

    val PROXY_PASSWORD = ConfigKey("proxy_password", "", { it }, { it })

    /** 让宿主 App 的网络请求也走模块代理。 */
    val APP_PROXY_ENABLED = ConfigKey("app_proxy_enabled", false, { it.toString() }, { it.toBoolean() })

    val WEBDAV_HOST = ConfigKey("webdav_host", "", { it }, { it })

    val WEBDAV_PORT = ConfigKey("webdav_port", "80", { it }, { it })

    val WEBDAV_HTTPS = ConfigKey("webdav_https", false, { it.toString() }, { it.toBoolean() })

    /** WebDAV 备份目录，默认 /PixivPlus/；可自定义为 /backup/pixiv 等。 */
    val WEBDAV_DIRECTORY = ConfigKey("webdav_directory", "/PixivPlus/", { it }, { it })

    val WEBDAV_USERNAME = ConfigKey("webdav_username", "", { it }, { it })

    val WEBDAV_PASSWORD = ConfigKey("webdav_password", "", { it }, { it })

    /** 本地备份文件夹的 SAF tree URI，仅保留在当前设备。 */
    val BACKUP_FOLDER_URI = ConfigKey("backup_folder_uri", "", { it }, { it })

    /** 日志导出的 SAF tree URI；留空使用公共 Download/pixivplus/log，仅保留在当前设备。 */
    val LOG_SAVE_FOLDER_URI = ConfigKey("log_save_folder_uri", "", { it }, { it })

    /** 小说保存（PDF / TXT）总开关。 */
    val NOVEL_SAVE_ENABLED = ConfigKey("novel_save_enabled", true, { it.toString() }, { it.toBoolean() })

    /** 插画原图 / ZIP 与 ugoira GIF 保存。 */
    val ILLUST_SAVE_ENABLED = ConfigKey("illust_save_enabled", true, { it.toString() }, { it.toBoolean() })
    val ILLUST_SAVE_FOLDER_URI = ConfigKey("illust_save_folder_uri", "", { it }, { it })
    val ILLUST_SAVE_INCLUDE_LINKS = ConfigKey("illust_save_include_links", false, { it.toString() }, { it.toBoolean() })
    val ILLUST_SAVE_NAME_TEMPLATE = ConfigKey("illust_save_name_template", "{author}_{title}", { it }, { it })
    val TASK_NOTIFICATIONS_ENABLED = ConfigKey("task_notifications_enabled", true, { it.toString() }, { it.toBoolean() })
    val TASK_LIST_ENABLED = ConfigKey("task_list_enabled", true, { it.toString() }, { it.toBoolean() })
    val TASK_HISTORY_ENABLED = ConfigKey("task_history_enabled", true, { it.toString() }, { it.toBoolean() })

    /** 简介与小说翻译总开关。 */
    val TRANSLATE_ENABLED = ConfigKey("translate_enabled", false, { it.toString() }, { it.toBoolean() })
    val IMAGE_TRANSLATE_ENABLED = ConfigKey("image_translate_enabled", false, { it.toString() }, { it.toBoolean() })
    val IMAGE_TRANSLATE_HOLD = ConfigKey("image_translate_hold", false, { it.toString() }, { it.toBoolean() })
    val IMAGE_TRANSLATE_MENU = ConfigKey("image_translate_menu", false, { it.toString() }, { it.toBoolean() })
    val MANGA_PREFETCH = ConfigKey("manga_prefetch", false, { it.toString() }, { it.toBoolean() })
    val IMAGE_PROGRESS_DIALOG = ConfigKey("image_progress_dialog", true, { it.toString() }, { it.toBoolean() })
    val IMAGE_FAILURE_DIALOG = ConfigKey("image_failure_dialog", true, { it.toString() }, { it.toBoolean() })
    val MANGA_NAR = ConfigKey("manga_nar", false, { it.toString() }, { it.toBoolean() })
    val MANGA_OCR_MODE = ConfigKey("manga_ocr_mode", "", { it }, { it })
    val MANGA_DETECT = ConfigKey("manga_detect", false, Boolean::toString, String::toBoolean)
    val MANGA_DETECTOR = ConfigKey("manga_detector", "", { it }, { it })
    val MANGA_SERVER = ConfigKey("manga_server", "", { it }, String::trim)
    val MANGA_TOKEN = ConfigKey("manga_token", "", { it }, String::trim)
    val MANGA_GRANT = ConfigKey("manga_grant", "", { it }, { it })
    val VISION_GRANT = ConfigKey("vision_grant", "", { it }, { it })
    val VISION_MODE = ConfigKey("vision_mode", "ASSIST", { it }, { it })
    val VISION_CUSTOM = ConfigKey("vision_custom", false, Boolean::toString, String::toBoolean)
    val VISION_BASE = ConfigKey("vision_base", "", { it }, String::trim)
    val VISION_MODEL = ConfigKey("vision_model", "", { it }, String::trim)
    val VISION_KEY = ConfigKey("vision_key", "", { it }, String::trim)
    val MANGA_DIRECTION = ConfigKey("manga_direction", "auto", { it },
        { value -> value.takeIf { it == "vertical" || it == "horizontal" } ?: "auto" })

    /** 翻译后端：google（默认）或 openai_chat（标准 Chat Completions 兼容接口）。 */
    val TRANSLATE_PROVIDER = ConfigKey("translate_provider", "google",
        com.heihun.pixivplus.core.translate.TranslationProvider::normalize,
        com.heihun.pixivplus.core.translate.TranslationProvider::normalize)

    val TRANSLATE_AI_BASE_URL = ConfigKey("translate_ai_base_url", "https://api.openai.com/v1",
        { it },
        com.heihun.pixivplus.core.translate.OpenAiTranslationPolicy::normalizeBaseUrl)
    val TRANSLATE_AI_MODEL = ConfigKey("translate_ai_model", "gpt-4o-mini",
        { it },
        com.heihun.pixivplus.core.translate.TranslationProvider::normalizeModel)
    /** API Key is local-only and must never be included in configuration backup files. */
    val TRANSLATE_AI_API_KEY = ConfigKey("translate_ai_api_key", "",
        { it },
        com.heihun.pixivplus.core.translate.TranslationProvider::normalizeApiKey)

    /** 翻译目标语言代码，如 zh-CN / zh-TW / en / ja / ko。 */
    val TRANSLATE_TARGET = ConfigKey("translate_target", "zh-CN", { it }, { it })

    /** 小说保存位置的 SAF tree URI，首次保存时由用户选择，仅保留在当前设备。 */
    val NOVEL_SAVE_FOLDER_URI = ConfigKey("novel_save_folder_uri", "", { it }, { it })

    /** 侧边栏精简模式：开启后隐藏 drawer_slim_items 列出的菜单项。 */
    val DRAWER_SLIM_ENABLED = ConfigKey("drawer_slim_enabled", false, { it.toString() }, { it.toBoolean() })

    val BOTTOM_SLIM_ENABLED = ConfigKey("bottom_slim_enabled", false, { it.toString() }, { it.toBoolean() })
    val BOTTOM_SLIM_ITEMS = ConfigKey("bottom_slim_items", "", { it }, { it })
    val MY_PAGE_SLIM_ENABLED = ConfigKey("my_page_slim_enabled", false, { it.toString() }, { it.toBoolean() })
    val MY_PAGE_SLIM_ITEMS = ConfigKey("my_page_slim_items", "", { it }, { it })

    /** 精简模式下隐藏的侧边栏菜单项资源名（drawer_menu_*），逗号分隔。 */
    val DRAWER_SLIM_ITEMS = ConfigKey(
        "drawer_slim_items",
        "drawer_menu_upload,drawer_menu_works,drawer_menu_collection,drawer_menu_novel_marker," +
            "drawer_menu_connections,drawer_menu_following,drawer_menu_follower,drawer_menu_mypixiv",
        { it },
        { it }
    )

    /** 备份内容范围：设置项（除屏蔽规则外的配置）。 */
    val BACKUP_INCLUDE_SETTINGS = ConfigKey("backup_include_settings", true, { it.toString() }, { it.toBoolean() })

    /** 备份内容范围：屏蔽规则（关键词 / 标签 / 作者）。 */
    val BACKUP_INCLUDE_FILTERS = ConfigKey("backup_include_filters", true, { it.toString() }, { it.toBoolean() })

    /** 备份内容范围：浏览历史与作者资料。 */
    val BACKUP_INCLUDE_HISTORY = ConfigKey("backup_include_history", true, { it.toString() }, { it.toBoolean() })

    /** 备份文件加密密码；留空表示不加密。仅保留在本机，不写入备份。 */
    val BACKUP_PASSWORD = ConfigKey("backup_password", "", { it }, { it })

    /** 不写入备份文件的敏感 / 设备相关配置；恢复时保留本机现有值。 */
    val LOCAL_ONLY_NAMES = setOf(
        MANGA_SERVER.name, MANGA_TOKEN.name, MANGA_GRANT.name, VISION_GRANT.name,
        VISION_BASE.name, VISION_MODEL.name, VISION_KEY.name, VISION_CUSTOM.name, VISION_MODE.name,
        UI_LANGUAGE.name,
        PROXY_PASSWORD.name,
        WEBDAV_PASSWORD.name,
        BACKUP_FOLDER_URI.name,
        LOG_SAVE_FOLDER_URI.name,
        NOVEL_SAVE_FOLDER_URI.name,
        ILLUST_SAVE_FOLDER_URI.name,
        BACKUP_PASSWORD.name,
        TRANSLATE_AI_API_KEY.name
    )

    val FILTER_KEYWORDS = ConfigKey("filter_keywords", "", { it }, { it })

    val FILTER_TAGS = ConfigKey("filter_tags", "", { it }, { it })

    val FILTER_AUTHORS = ConfigKey("filter_authors", "", { it }, { it })

    val FILTER_CASE_SENSITIVE = ConfigKey("filter_case_sensitive", false, { it.toString() }, { it.toBoolean() })

    val FILTER_MIN_VIEWS = ConfigKey("filter_min_views", "0", FilterThreshold::normalize, FilterThreshold::normalize)

    val FILTER_MIN_BOOKMARKS = ConfigKey("filter_min_bookmarks", "0", FilterThreshold::normalize, FilterThreshold::normalize)

    val FILTER_METRICS_SEARCH_ONLY = ConfigKey("filter_metrics_search_only", false, { it.toString() }, { it.toBoolean() })

    val FILTER_SEARCH_AUTO_PAGING = ConfigKey("filter_search_auto_paging", false, { it.toString() }, { it.toBoolean() })

    val FILTER_SEARCH_RATE_VALUE = ConfigKey("filter_search_rate_value", "1", { it }, { it })

    val FILTER_SEARCH_RATE_UNIT = ConfigKey("filter_search_rate_unit", "seconds",
        com.heihun.pixivplus.core.net.SearchSupplementRate::normalizeUnit,
        com.heihun.pixivplus.core.net.SearchSupplementRate::normalizeUnit)

    val HISTORY_RETENTION_DAYS = ConfigKey("history_retention_days", "30", { it }, { it })

    val HISTORY_PAUSED = ConfigKey("history_paused", false, { it.toString() }, { it.toBoolean() })
}

package com.heihun.pixivplus.core.config

/** Independent of caption/novel translation. Disabling never rewrites entry/model/service choices. */
internal object ImageTranslationPolicy {
    fun enabled(store: ConfigStore): Boolean = store.get(ConfigKeys.IMAGE_TRANSLATE_ENABLED) &&
        (store.get(ConfigKeys.IMAGE_TRANSLATE_HOLD) || store.get(ConfigKeys.IMAGE_TRANSLATE_MENU))

    fun holdEnabled(store: ConfigStore): Boolean = store.get(ConfigKeys.IMAGE_TRANSLATE_ENABLED) &&
        store.get(ConfigKeys.IMAGE_TRANSLATE_HOLD)

    fun menuEnabled(store: ConfigStore): Boolean = store.get(ConfigKeys.IMAGE_TRANSLATE_ENABLED) &&
        store.get(ConfigKeys.IMAGE_TRANSLATE_MENU)

    /** Used both on upgrade and when restoring a backup made before the master switch existed. */
    fun migrate(values: Map<String, String>): Map<String, String> = values.toMutableMap().apply {
        if (!containsKey(ConfigKeys.IMAGE_TRANSLATE_HOLD.name) && !containsKey(ConfigKeys.IMAGE_TRANSLATE_MENU.name)) {
            val legacy = get(ConfigKeys.TRANSLATE_ENABLED.name)?.toBoolean() ?: false
            put(ConfigKeys.IMAGE_TRANSLATE_HOLD.name, legacy.toString())
            put(ConfigKeys.IMAGE_TRANSLATE_MENU.name, legacy.toString())
        }
        if (!containsKey(ConfigKeys.IMAGE_TRANSLATE_ENABLED.name)) {
            val enabled = get(ConfigKeys.IMAGE_TRANSLATE_HOLD.name).toBoolean() ||
                get(ConfigKeys.IMAGE_TRANSLATE_MENU.name).toBoolean()
            put(ConfigKeys.IMAGE_TRANSLATE_ENABLED.name, enabled.toString())
        }
    }
}

package com.heihun.pixivplus.core.config

import org.junit.Assert.*
import org.junit.Test

class ImageTranslationPolicyTest {
    private val master = ConfigKeys.IMAGE_TRANSLATE_ENABLED.name
    private val hold = ConfigKeys.IMAGE_TRANSLATE_HOLD.name
    private val menu = ConfigKeys.IMAGE_TRANSLATE_MENU.name
    private val text = ConfigKeys.TRANSLATE_ENABLED.name
    private fun settings(vararg values: Pair<String, String>): ConfigStore = Store(mapOf(*values))

    @Test fun allMasterAndEntryCombinations() {
        for (m in listOf(false, true)) for (h in listOf(false, true)) for (u in listOf(false, true)) {
            val store = settings(master to "$m", hold to "$h", menu to "$u")
            assertEquals(m && (h || u), ImageTranslationPolicy.enabled(store))
            assertEquals(m && h, ImageTranslationPolicy.holdEnabled(store))
            assertEquals(m && u, ImageTranslationPolicy.menuEnabled(store))
        }
    }
    @Test fun textTranslationDoesNotEnableImages() {
        assertFalse(ImageTranslationPolicy.enabled(settings(text to "true")))
    }
    @Test fun imagesDoNotRequireTextTranslation() {
        assertTrue(ImageTranslationPolicy.enabled(settings(master to "true", menu to "true", text to "false")))
    }
    @Test fun newInstallStartsDisabled() {
        val result = ImageTranslationPolicy.migrate(emptyMap())
        assertEquals("false", result[master]); assertEquals("false", result[hold]); assertEquals("false", result[menu])
        assertFalse(ImageTranslationPolicy.enabled(Store(result)))
    }
    @Test fun legacyCombinedSwitchPreservesPreviousEntryMigration() {
        val result = ImageTranslationPolicy.migrate(mapOf(text to "true"))
        assertEquals("true", result[master]); assertEquals("true", result[hold]); assertEquals("true", result[menu])
    }
    @Test fun oldLongPressOnlyKeepsItsChoice() {
        val result = ImageTranslationPolicy.migrate(mapOf(hold to "true", menu to "false", text to "false"))
        assertEquals("true", result[master]); assertEquals("false", result[menu])
        assertEquals("false", result[text])
    }
    @Test fun oldMenuOnlyKeepsItsChoice() {
        val result = ImageTranslationPolicy.migrate(mapOf(hold to "false", menu to "true"))
        assertEquals("true", result[master]); assertEquals("false", result[hold])
    }
    @Test fun bothOldEntriesDisabledDoNotFollowTextSwitch() {
        val result = ImageTranslationPolicy.migrate(mapOf(hold to "false", menu to "false", text to "true"))
        assertEquals("false", result[master])
    }
    @Test fun onePersistedEntryDoesNotFillOtherFromTextTranslation() {
        val result = ImageTranslationPolicy.migrate(mapOf(hold to "false", text to "true"))
        assertEquals("false", result[master]); assertFalse(result.containsKey(menu))
    }
    @Test fun explicitDisabledMasterIsNeverReenabledByUpgradeOrRestore() {
        val original = mapOf(master to "false", hold to "true", menu to "true")
        assertEquals(original, ImageTranslationPolicy.migrate(original))
        assertFalse(ImageTranslationPolicy.enabled(Store(ImageTranslationPolicy.migrate(original))))
    }
    @Test fun explicitMasterWithNoEntriesDoesNotInventEnabledEntry() {
        val result = ImageTranslationPolicy.migrate(mapOf(master to "true"))
        assertEquals("true", result[master]); assertFalse(ImageTranslationPolicy.enabled(Store(result)))
    }
    @Test fun turningOffKeepsModelsProvidersGrantsAndEntryChoices() {
        val store = Store(mapOf(master to "true", hold to "true", menu to "false",
            "manga_ocr_mode" to "NAR", "vision_grant" to "synthetic", "translate_provider" to "OPENAI_CHAT"))
        val before = store.values.toMap()
        store.put(ConfigKeys.IMAGE_TRANSLATE_ENABLED, false)
        assertFalse(ImageTranslationPolicy.enabled(store))
        assertEquals(before + (master to "false"), store.values)
        store.put(ConfigKeys.IMAGE_TRANSLATE_ENABLED, true)
        assertTrue(ImageTranslationPolicy.holdEnabled(store)); assertFalse(ImageTranslationPolicy.menuEnabled(store))
        assertEquals(before, store.values)
    }
    @Test fun migrationIsIdempotentAndDoesNotMutateInput() {
        val input = mutableMapOf(menu to "true", "manga_detector" to "D")
        val copy = input.toMap()
        val migrated = ImageTranslationPolicy.migrate(input)
        assertEquals(copy, input)
        assertEquals(migrated, ImageTranslationPolicy.migrate(migrated))
    }
    @Test fun malformedEntryCannotSilentlyEnableImages() {
        val result = ImageTranslationPolicy.migrate(mapOf(menu to "not-a-boolean"))
        assertEquals("false", result[master])
    }
    private class Store(initial: Map<String, String>) : ConfigStore {
        val values = initial.toMutableMap()
        override fun <T> get(key: ConfigKey<T>): T = values[key.name]?.let(key.decode) ?: key.defaultValue
        override fun <T> put(key: ConfigKey<T>, value: T) { values[key.name] = key.encode(value) }
        override fun addListener(key: ConfigKey<*>, listener: (Any?) -> Unit) = Unit
        override fun removeListener(listener: (Any?) -> Unit) = Unit
    }
}

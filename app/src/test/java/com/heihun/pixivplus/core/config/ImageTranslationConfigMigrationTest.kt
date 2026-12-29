package com.heihun.pixivplus.core.config

import android.content.SharedPreferences
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

class ImageTranslationConfigMigrationTest {
    private val master = ConfigKeys.IMAGE_TRANSLATE_ENABLED.name
    private val hold = ConfigKeys.IMAGE_TRANSLATE_HOLD.name
    private val menu = ConfigKeys.IMAGE_TRANSLATE_MENU.name

    @Test fun upgradePersistsMasterFromExistingEntries() {
        val prefs = Preferences(mapOf(hold to "true", menu to "false"))
        val config = ConfigManager(prefs.value)
        assertTrue(config.get(ConfigKeys.IMAGE_TRANSLATE_ENABLED))
        assertEquals("true", prefs.values[master])
        assertEquals("false", prefs.values[menu])
    }
    @Test fun disabledMasterSurvivesRestartAndEntryEdits() {
        val prefs = Preferences(mapOf(hold to "true", menu to "true", master to "false"))
        val config = ConfigManager(prefs.value)
        config.put(ConfigKeys.IMAGE_TRANSLATE_MENU, false)
        assertFalse(ImageTranslationPolicy.enabled(ConfigManager(prefs.value)))
        assertEquals("false", prefs.values[master])
        assertEquals("true", prefs.values[hold])
    }
    @Test fun restoringOldBackupDerivesMasterImmediatelyWithoutRestart() {
        val prefs = Preferences(mapOf(master to "false"))
        val config = ConfigManager(prefs.value)
        config.restoreStrings(mapOf(menu to "true", hold to "false"))
        assertTrue(ImageTranslationPolicy.menuEnabled(config))
        assertEquals("true", prefs.values[master])
    }
    @Test fun restoringNewDisabledBackupPreservesMasterAndSubswitches() {
        val config = ConfigManager(Preferences().value)
        config.restoreStrings(mapOf(master to "false", menu to "true", hold to "true"))
        assertFalse(ImageTranslationPolicy.enabled(config))
        assertTrue(config.get(ConfigKeys.IMAGE_TRANSLATE_HOLD))
        assertTrue(config.get(ConfigKeys.IMAGE_TRANSLATE_MENU))
    }
    @Test fun blankRestoreDisablesImagesAndKeepsLocalOnlyCredentials() {
        val config = ConfigManager(Preferences(mapOf(ConfigKeys.TRANSLATE_AI_API_KEY.name to "synthetic")).value)
        config.restoreStrings(emptyMap())
        assertFalse(ImageTranslationPolicy.enabled(config))
        assertEquals("synthetic", config.get(ConfigKeys.TRANSLATE_AI_API_KEY))
    }
    @Test fun freshInstallStaysOffAfterTurningOnOnlyAnEntry() {
        val prefs = Preferences()
        val config = ConfigManager(prefs.value)
        config.put(ConfigKeys.IMAGE_TRANSLATE_HOLD, true)
        assertFalse(ImageTranslationPolicy.enabled(config))
        assertFalse(ImageTranslationPolicy.enabled(ConfigManager(prefs.value)))
    }

    /** Minimal atomic preferences fake; no Android storage, models, network or services. */
    private class Preferences(initial: Map<String, String> = emptyMap()) {
        val values = initial.toMutableMap()
        val value: SharedPreferences = Proxy.newProxyInstance(SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) {
                "getString" -> values[args!![0]] ?: args[1]
                "contains" -> values.containsKey(args!![0])
                "getAll" -> values.toMap()
                "edit" -> editor()
                "registerOnSharedPreferenceChangeListener", "unregisterOnSharedPreferenceChangeListener" -> null
                else -> error(method.name)
            }
        } as SharedPreferences

        private fun editor(): SharedPreferences.Editor {
            val changes = mutableMapOf<String, String?>()
            var clear = false
            return Proxy.newProxyInstance(SharedPreferences.Editor::class.java.classLoader,
                arrayOf(SharedPreferences.Editor::class.java)) { proxy, method, args ->
                when (method.name) {
                    "putString" -> { changes[args!![0] as String] = args[1] as? String; proxy }
                    "clear" -> { clear = true; proxy }
                    "apply", "commit" -> {
                        if (clear) values.clear()
                        changes.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
                        if (method.name == "commit") true else null
                    }
                    else -> error(method.name)
                }
            } as SharedPreferences.Editor
        }
    }
}

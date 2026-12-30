package com.heihun.pixivplus.feature

import com.heihun.pixivplus.core.Host

interface FeatureModule {

    val id: String

    val displayName: String

    /** Existing features have no registry-level process restriction. Do not invent one for diagnostics. */
    val isTargetProcess: Boolean get() = true

    val isAvailable: Boolean get() = com.heihun.pixivplus.adapt.HostVersionProfile.forHost(
        Host.versionName, Host.versionCode) != null

    fun init(host: Host)

    fun hook(host: Host)

    fun onConfigChanged(host: Host)

    fun onLanguageChanged(host: Host) { }

    fun onRuntimeReady(host: Host) {
    }
}

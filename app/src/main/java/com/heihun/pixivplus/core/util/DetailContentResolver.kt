package com.heihun.pixivplus.core.util

import android.app.Activity
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.feature.novelsave.NovelSaveHostContract

internal object DetailContentResolver {
    fun currentEntity(activity: Activity): Any? {
        val contract = DetailContentHostContract.forHost(Host.versionName, Host.versionCode) ?: return null
        if (activity.javaClass.name == NovelSaveHostContract.ACTIVITY) {
            val novel = NovelSaveHostContract.forHost(Host.versionName, Host.versionCode) ?: return null
            if (novel.novelId(activity) == null) return null
            return ReflectUtil.readField(activity, "r")
        }
        return DetailPagerResolver.currentItem(activity)?.takeIf { contract.workId(it) != null }
    }

    fun target(activity: Activity): DetailContentTarget? {
        val entity = currentEntity(activity) ?: return null
        val contract = DetailContentHostContract.forHost(Host.versionName, Host.versionCode) ?: return null
        return contract.workId(entity)?.let { DetailContentTarget(entity, it) }
    }

    fun isCurrent(activity: Activity, target: DetailContentTarget): Boolean {
        if (activity.isFinishing || activity.isDestroyed || !ForegroundActivityTracker.isResumed(activity)) return false
        val entity = currentEntity(activity)
        val contract = DetailContentHostContract.forHost(Host.versionName, Host.versionCode) ?: return false
        return target.matches(entity, contract.workId(entity))
    }
}

package com.heihun.pixivplus.core.util

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/** Dialog/PopupMenu 会夺走窗口焦点，但不会暂停 Activity；据生命周期判断页面是否仍在前台。 */
object ForegroundActivityTracker {
    private val installed = AtomicBoolean(false)
    private var resumed = WeakReference<Activity>(null)

    fun install(application: Application?) {
        if (application == null || !installed.compareAndSet(false, true)) return
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) { resumed = WeakReference(activity) }
            override fun onActivityPaused(activity: Activity) { if (resumed.get() === activity) resumed.clear() }
            override fun onActivityCreated(activity: Activity, state: Bundle?) { }
            override fun onActivityStarted(activity: Activity) { }
            override fun onActivityStopped(activity: Activity) { }
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) { }
            override fun onActivityDestroyed(activity: Activity) { if (resumed.get() === activity) resumed.clear() }
        })
    }

    fun isResumed(activity: Activity) = resumed.get() === activity && !activity.isFinishing && !activity.isDestroyed

    fun resumedActivity(): Activity? = resumed.get()?.takeIf { !it.isFinishing && !it.isDestroyed }
}

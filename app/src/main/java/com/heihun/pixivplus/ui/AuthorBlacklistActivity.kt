package com.heihun.pixivplus.ui

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.ComponentName
import android.os.Bundle
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.i18n.I18n
import com.heihun.pixivplus.core.i18n.SettingsText as S
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.navigation.AuthorBlacklistEntryPolicy as Entry
import com.heihun.pixivplus.core.navigation.StandaloneHostContract
import com.heihun.pixivplus.core.util.ForegroundActivityTracker
import com.heihun.pixivplus.ui.panel.AuthorBlacklistPage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge

/** 真正独立的 Activity，在宿主进程运行，继续使用宿主私有配置/资料数据库。 */
class AuthorBlacklistActivity : Activity() {
    private var page: AuthorBlacklistPage.Page? = null
    private val languageChanged: () -> Unit = {
        if (!isFinishing && !isDestroyed) {
            val state = Bundle()
            page?.save?.invoke(state)
            render(state)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val dark = UiKit.colors(this).isDark
        setTheme(if (dark) android.R.style.Theme_DeviceDefault_NoActionBar else android.R.style.Theme_DeviceDefault_Light_NoActionBar)
        super.onCreate(savedInstanceState)
        title = S.AUTHOR_BLACKLIST()
        WindowCompat.setDecorFitsSystemWindows(window, true)
        val palette = UiKit.colors(this)
        window.statusBarColor = palette.surface
        window.navigationBarColor = palette.surface
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !palette.isDark
            isAppearanceLightNavigationBars = !palette.isDark
        }
        render(savedInstanceState)
        I18n.addListener(languageChanged)
    }

    private fun render(state: Bundle?) {
        page?.dispose?.invoke()
        page = AuthorBlacklistPage.create(this, state)
        setContentView(page!!.view)
    }

    override fun onResume() {
        super.onResume()
        page?.refresh?.invoke()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        page?.save?.invoke(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        I18n.removeListener(languageChanged)
        page?.dispose?.invoke()
        page = null
        super.onDestroy()
    }

    companion object {
        private var installed = false

        fun install(host: Host) {
            if (installed || !host.isMainProcess || !StandaloneHostContract.supports(host.versionName, host.versionCode)) return
            try {
                val app = host.application ?: return
                @Suppress("DEPRECATION")
                val shell = app.packageManager.getActivityInfo(ComponentName(Entry.HOST, Entry.STUB), 0)
                check(StandaloneHostContract.acceptsShell(shell.packageName, shell.name, shell.exported,
                    shell.enabled, shell.launchMode, shell.processName, shell.permission))
                check(Activity::class.java.isAssignableFrom(Class.forName(Entry.STUB, false, host.classLoader)))
                ForegroundActivityTracker.install(app)
                val create = Instrumentation::class.java.getDeclaredMethod("newActivity", ClassLoader::class.java,
                    String::class.java, Intent::class.java)
                XposedBridge.hookMethod(create, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val intent = param.args[2] as? Intent ?: return
                        val image = intent.action == Entry.IMAGE_ACTION
                        if (!Entry.matches(param.args[1] as? String, intent.component?.packageName,
                                intent.component?.className, intent.action, {
                                    intent.setExtrasClassLoader(host.classLoader)
                                    intent.getStringExtra(if (image) Entry.IMAGE_EXTRA else Entry.EXTRA)
                                },
                                intent.data != null, intent.selector != null, image)) return
                        // 不让宿主 ClassLoader 解析模块类，也不运行原壳的 onCreate/业务逻辑。
                        param.result = if (image) ImageTranslationActivity() else AuthorBlacklistActivity()
                    }
                })
                installed = true
                ModuleLog.i("AuthorBlacklist", "${host.versionName} verified blacklist/image settings activity bridge installed")
            } catch (t: Exception) {
                ModuleLog.w("AuthorBlacklist", "standalone activity bridge unavailable", t)
            }
        }

        fun open(activity: Activity, image: Boolean = false): Boolean {
            if (!installed || !ForegroundActivityTracker.isResumed(activity)) return false
            return try {
                // 保留普通 Activity 返回栈，不使用 NEW_TASK/CLEAR_TOP，也不关闭来源设置面板。
                val intent = if (image) Intent(Entry.IMAGE_ACTION).putExtra(Entry.IMAGE_EXTRA, Entry.IMAGE_MARKER)
                    else Intent(Entry.ACTION).putExtra(Entry.EXTRA, Entry.MARKER)
                activity.startActivity(intent.setClassName(Host.PACKAGE, Entry.STUB))
                true
            } catch (t: Exception) {
                ModuleLog.w("AuthorBlacklist", "standalone activity launch failed", t)
                false
            }
        }
    }
}

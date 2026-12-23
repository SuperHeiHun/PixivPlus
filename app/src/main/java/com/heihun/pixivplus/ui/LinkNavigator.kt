package com.heihun.pixivplus.ui

import android.app.Activity
import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.widget.Toast
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.i18n.WorkText as W
import com.heihun.pixivplus.core.i18n.PanelText as P
import com.heihun.pixivplus.core.translate.CaptionLinks
import com.heihun.pixivplus.core.translate.LinkNavigationPolicy
import com.heihun.pixivplus.core.util.DetailPagerResolver
import com.heihun.pixivplus.core.util.ForegroundActivityTracker
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.ui.panel.ConfirmDialog
import java.util.WeakHashMap

/** 模块链接和宿主 ACTION_VIEW 共用；一次放行只在当前调用栈有效。 */
internal object LinkNavigator {
    private val bypass = ThreadLocal<Boolean>()
    private val pending = WeakHashMap<Activity, Boolean>()
    fun isDispatching() = bypass.get() == true

    fun dispatch(context: Context, link: CaptionLinks.Link, isCurrent: () -> Boolean = { true }, action: (() -> Unit)? = null) {
        val activity = DetailPagerResolver.activityOf(context)
        val open = action ?: { openNow(context, link) }
        if (!LinkNavigationPolicy.needsConfirmation(
                ConfigStoreRegistry.store.get(ConfigKeys.EXTERNAL_LINK_CONFIRM_ENABLED), link)) {
            if (isCurrent()) approved(open)
            return
        }
        if (Looper.myLooper() != Looper.getMainLooper() || activity == null ||
            !ForegroundActivityTracker.isResumed(activity)) return
        if (pending[activity] == true) return
        pending[activity] = true
        val shown = ConfirmDialog.show(activity, W.EXTERNAL_LINK_TITLE(), W.EXTERNAL_LINK_MESSAGE(link.webUrl),
            onDismiss = { pending.remove(activity) },
            selectableMessage = true,
            auxiliaryLabel = W.EXTERNAL_LINK_COPY(),
            onAuxiliary = {
                // Copy exactly the displayed original URL, never the warning or the deep-link fallback.
                try {
                    val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    if (clipboard == null) {
                        Toast.makeText(activity, W.EXTERNAL_LINK_COPY_FAILED(), Toast.LENGTH_SHORT).show()
                    } else {
                        clipboard.setPrimaryClip(ClipData.newPlainText(W.EXTERNAL_LINK_COPY(), link.webUrl))
                        Toast.makeText(activity, P.COPIED(), Toast.LENGTH_SHORT).show()
                    }
                } catch (_: Exception) {
                    Toast.makeText(activity, W.EXTERNAL_LINK_COPY_FAILED(), Toast.LENGTH_SHORT).show()
                }
            }) {
            if (ForegroundActivityTracker.isResumed(activity) && isCurrent()) approved(open)
        }
        if (!shown) pending.remove(activity) // 显示失败不放行。
    }

    private fun approved(action: () -> Unit) {
        val previous = bypass.get()
        bypass.set(true)
        try { action() } finally { if (previous == null) bypass.remove() else bypass.set(previous) }
    }

    private fun openNow(context: Context, link: CaptionLinks.Link) {
        for (url in listOf(link.deepLink, link.webUrl).distinct()) try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            if (url.startsWith("pixiv://")) intent.setPackage(Host.PACKAGE)
            if (DetailPagerResolver.activityOf(context) == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return
        } catch (_: Exception) { }
        Toast.makeText(context, W.CAPTION_LINK_OPEN_FAILED(), Toast.LENGTH_LONG).show()
    }
}

package com.heihun.pixivplus.feature.authorprofile

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.i18n.WorkText as W
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.net.AuthorProfileContent
import com.heihun.pixivplus.core.net.AuthorProfileFix
import com.heihun.pixivplus.core.net.AuthorProfileLink
import com.heihun.pixivplus.core.translate.CaptionLinks
import com.heihun.pixivplus.core.util.ReflectUtil
import com.heihun.pixivplus.feature.ConfigurableFeature
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.R
import com.heihun.pixivplus.ui.LinkNavigator
import com.heihun.pixivplus.ui.UiKit
import de.robv.android.xposed.XC_MethodHook
import com.heihun.pixivplus.feature.DiagnosticHookBridge as XposedBridge
import java.lang.reflect.Field
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min

/** Adds a native, clickable section after the real UserProfile RecyclerView Compose header. */
internal class AuthorProfileLinksFeature : ConfigurableFeature(
    "author_profile_links", "作者主页简介与外链恢复", ConfigKeys.AUTHOR_PROFILE_ENABLED
) {
    private val pages = WeakHashMap<Any, ProfilePage>()
    private val biosByAuthor = ConcurrentHashMap<Long, String>()
    private val bioLinks = AuthorProfileBioLinks(::isEnabled)
    private var installed = false
    private var contract: AuthorProfileHostContract? = null

    override fun hook(host: Host) {
        if (installed) return
        val profile = AuthorProfileHostContract.forHost(host.versionName, host.versionCode) ?: return
        val activityClass = ReflectUtil.loadClass(host.classLoader, PROFILE_ACTIVITY) ?: return
        val bindingType = ReflectUtil.findMethod(activityClass, profile.bindingGetter)?.returnType ?: return
        if (ReflectUtil.findField(bindingType, "l")?.type?.name != RECYCLER_VIEW ||
            ReflectUtil.findField(bindingType, "f")?.type?.name != "androidx.coordinatorlayout.widget.CoordinatorLayout") return
        val adapterType = ReflectUtil.loadClass(host.classLoader, profile.adapter) ?: return
        if (ReflectUtil.findField(adapterType, "u")?.type?.name != profile.userClass) return
        contract = profile
        val create = ReflectUtil.findMethod(activityClass, "onCreate", android.os.Bundle::class.java) ?: return
        try {
            XposedBridge.hookMethod(create, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (param.hasThrowable()) return
                    (param.thisObject as? Activity)?.let { activity ->
                        try { installPage(activity) }
                        catch (t: Throwable) { ModuleLog.w(displayName, "profile layout hook failed (${t.javaClass.simpleName})", t) }
                    }
                }
            })
            ReflectUtil.findMethod(activityClass, "onDestroy")?.let { destroy ->
                XposedBridge.hookMethod(destroy, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val activity = param.thisObject as? Activity ?: return
                        val binding = binding(activity) ?: return
                        val recycler = ReflectUtil.readField(binding, "l") ?: return
                        synchronized(pages) { pages.remove(recycler) }?.dispose()
                    }
                })
            }
            com.heihun.pixivplus.feature.HookDiagnostics.requireHooks("Profile adapter") { hookProfileAdapter(host) }
            com.heihun.pixivplus.feature.HookDiagnostics.requireHooks("Biography links") { bioLinks.install(host) }
            com.heihun.pixivplus.feature.HookDiagnostics.requireHooks("Profile scroll") { hookRecyclerScroll(host) }
            installed = true
            com.heihun.pixivplus.feature.HookDiagnostics.installed()
            ModuleLog.i(displayName, "${host.versionName} profile RecyclerView header layout hooks installed")
        } catch (t: Throwable) {
            ModuleLog.w(displayName, "profile layout hooks failed (${t.javaClass.simpleName})", t)
        }
    }

    override fun onConfigChanged(host: Host) {
        bioLinks.refresh()
        val snapshot = synchronized(pages) { pages.values.toList() }
        snapshot.forEach { page ->
            page.activity.runOnUiThread {
                if (!page.activity.isFinishing && !page.activity.isDestroyed) page.refreshEnabledState()
            }
        }
    }

    private fun isEnabled(): Boolean = try {
        ConfigStoreRegistry.store.get(ConfigKeys.AUTHOR_PROFILE_ENABLED)
    } catch (_: Throwable) {
        false
    }

    private fun hookProfileAdapter(host: Host) {
        val profile = contract ?: return
        val adapterClass = sequenceOf(profile.adapter, "defpackage.${profile.adapter}")
            .mapNotNull { ReflectUtil.loadClass(host.classLoader, it) }.firstOrNull() ?: run {
            ModuleLog.w(displayName, "profile adapter class not found; native biography hook skipped")
            return
        }
        val methods = ReflectUtil.findMethods(adapterClass, "onBindViewHolder", 2)
            .filter { it.declaringClass == adapterClass && it.parameterTypes[1] == Int::class.javaPrimitiveType }
        if (methods.isEmpty()) {
            ModuleLog.w(displayName, "profile adapter bind method not found")
            return
        }
        val callback = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!isEnabled()) return
                val holder = param.args.getOrNull(0) ?: return
                if (holder.javaClass.name !in setOf(profile.headerHolder, "defpackage.${profile.headerHolder}")) return
                if ((param.args.getOrNull(1) as? Int) != PROFILE_HEADER_POSITION) return
                val adapter = param.thisObject ?: return
                val user = ReflectUtil.readField(adapter, "u") ?: return
                if (user.javaClass.name != profile.userClass) return
                val authorId = ReflectUtil.readField(user, profile.idField) as? Long ?: return
                val bio = biosByAuthor[authorId]?.takeIf(String::isNotBlank) ?: return
                val comment = ReflectUtil.readField(user, profile.commentField) as? String
                if (!comment.isNullOrBlank()) return
                val field = ReflectUtil.findField(adapter.javaClass, "u") ?: return
                val replacement = copyUserWithComment(user, bio) ?: return
                try {
                    field.isAccessible = true
                    param.setObjectExtra(ORIGINAL_USER_EXTRA, user)
                    param.setObjectExtra(ADAPTER_USER_FIELD_EXTRA, field)
                    field.set(adapter, replacement)
                    ModuleLog.i(displayName, "native biography supplied to original Compose header")
                } catch (t: Throwable) {
                    ModuleLog.w(displayName, "native biography bind failed (${t.javaClass.simpleName})", t)
                }
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                val original = param.getObjectExtra(ORIGINAL_USER_EXTRA) ?: return
                val field = param.getObjectExtra(ADAPTER_USER_FIELD_EXTRA) as? Field ?: return
                try {
                    field.set(param.thisObject, original)
                } catch (t: Throwable) {
                    ModuleLog.w(displayName, "profile adapter user restore failed (${t.javaClass.simpleName})", t)
                }
            }
        }
        methods.forEach { XposedBridge.hookMethod(it, callback) }
        ModuleLog.i(displayName, "native profile biography bind hook installed")
    }

    private fun copyUserWithComment(user: Any, comment: String): Any? {
        return contract?.copyUserWithComment(user, comment)
    }

    private fun installPage(activity: Activity) {
        if (activity.intent?.getLongExtra(USER_ID_EXTRA, -1L)?.let { it > 0L } != true) return
        val binding = binding(activity) ?: return
        val recycler = ReflectUtil.readField(binding, "l") as? ViewGroup ?: return
        val container = ReflectUtil.readField(binding, "f") as? ViewGroup ?: recycler.parent as? ViewGroup ?: return
        synchronized(pages) { if (pages.containsKey(recycler)) return }
        val page = ProfilePage(activity, recycler, container, activity.intent.getLongExtra(USER_ID_EXTRA, -1L))
        synchronized(pages) { pages[recycler] = page }
        page.install()
        ModuleLog.i(displayName, "profile page view registered")
        loadPage(page)
    }

    private fun loadPage(page: ProfilePage) {
        if (!isEnabled() || page.activity.isFinishing || page.activity.isDestroyed) return
        AuthorProfileFix.load(page.authorId) { content ->
            if (page.activity.isFinishing || page.activity.isDestroyed || !isEnabled()) return@load
            ModuleLog.i(displayName, "profile data ${if (content == null) "unavailable" else "loaded standaloneLinks=${content.links.size} bioChars=${content.bio.length}"}")
            page.show(content)
        }
    }

    private fun binding(activity: Activity): Any? =
        contract?.let { ReflectUtil.invoke(activity, ReflectUtil.findMethod(activity.javaClass, it.bindingGetter)) }

    private fun hookRecyclerScroll(host: Host) {
        val recyclerClass = ReflectUtil.loadClass(host.classLoader, RECYCLER_VIEW) ?: return
        val scrollMethods = ReflectUtil.findMethods(recyclerClass, "dispatchOnScrolled", 2)
            .filter { it.parameterTypes.all { type -> type == Int::class.javaPrimitiveType } }
        if (scrollMethods.isEmpty()) {
            ModuleLog.w(displayName, "RecyclerView scroll dispatch method not found")
            return
        }
        for (method in scrollMethods) XposedBridge.hookMethod(method, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                synchronized(pages) { pages[param.thisObject] }?.syncPosition()
            }
        })
    }

    private inner class ProfilePage(
        val activity: Activity,
        private val recycler: ViewGroup,
        private val container: ViewGroup,
        val authorId: Long
    ) {
        private val overlay = FrameLayout(activity)
        private var cardView: View? = null
        private var header: View? = null
        private var originalBottomMargin = 0
        private var reservedHeight = 0
        private var data: AuthorProfileContent? = null
        private var loggedMissingHeader = false
        private var loggedPositioned = false
        private val globalLayoutListener = ViewTreeObserver.OnGlobalLayoutListener { syncPosition() }

        fun install() {
            overlay.visibility = View.GONE
            overlay.isClickable = false
            overlay.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            container.addView(overlay, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0))
            recycler.viewTreeObserver.addOnGlobalLayoutListener(globalLayoutListener)
            recycler.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> syncPosition() }
            syncPosition()
        }

        fun show(content: AuthorProfileContent?) {
            if (content == null) return
            if (!isEnabled()) return
            bioLinks.update(authorId, content)
            if (content.bio.isNotBlank()) biosByAuthor[authorId] = content.bio
            refreshNativeBio()
            if (content.links.isEmpty()) {
                ModuleLog.i(displayName, "profile data has no standalone public links")
                hideLinks()
                return
            }
            data = content
            val card = buildCard(content)
            cardView = card
            overlay.removeAllViews()
            overlay.addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
            val width = (container.width - UiKit.dp(activity, 32)).coerceAtLeast(UiKit.dp(activity, 160))
            card.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            reservedHeight = card.measuredHeight + UiKit.dp(activity, 4)
            val headerNow = findHeader()
            if (headerNow != null) setHeaderSpace(headerNow)
            overlay.layoutParams = overlay.layoutParams.apply { height = reservedHeight }
            overlay.requestLayout()
            syncPosition()
        }

        fun refreshEnabledState() {
            if (!isEnabled()) {
                hideLinks()
                refreshNativeBio()
                return
            }
            loadPage(this)
        }

        private fun refreshNativeBio() {
            val profile = contract ?: return
            val adapter = ReflectUtil.invoke(recycler, ReflectUtil.findMethod(recycler.javaClass, "getAdapter")) ?: return
            val user = ReflectUtil.readField(adapter, "u") ?: return
            if (user.javaClass.name != profile.userClass) return
            val userId = ReflectUtil.readField(user, profile.idField) as? Long ?: return
            if (userId != authorId) return
            val count = ReflectUtil.invoke(adapter, ReflectUtil.findMethod(adapter.javaClass, "getItemCount")) as? Int ?: 0
            if (count <= PROFILE_HEADER_POSITION) return
            val notifyChanged = ReflectUtil.findMethod(adapter.javaClass, "notifyItemChanged", Int::class.javaPrimitiveType!!)
            ReflectUtil.invoke(adapter, notifyChanged, PROFILE_HEADER_POSITION)
        }

        private fun hideLinks() {
            data = null
            cardView = null
            reservedHeight = 0
            overlay.removeAllViews()
            overlay.visibility = View.GONE
            restoreHeaderSpace()
        }

        fun syncPosition() {
            if (!isEnabled() || activity.isFinishing || activity.isDestroyed || data == null || cardView == null ||
                reservedHeight <= 0 || !container.isAttachedToWindow) {
                overlay.visibility = View.GONE
                return
            }
            val currentHeader = findHeader()
            if (currentHeader == null) {
                if (!loggedMissingHeader && data != null) {
                    loggedMissingHeader = true
                    ModuleLog.w(displayName, "profile header holder is not attached")
                }
                overlay.visibility = View.GONE
                return
            }
            loggedMissingHeader = false
            if (header !== currentHeader) setHeaderSpace(currentHeader)
            val headerLocation = IntArray(2)
            val containerLocation = IntArray(2)
            val recyclerLocation = IntArray(2)
            currentHeader.getLocationOnScreen(headerLocation)
            container.getLocationOnScreen(containerLocation)
            recycler.getLocationOnScreen(recyclerLocation)
            val top = headerLocation[1] - containerLocation[1] + currentHeader.height + originalBottomMargin
            val recyclerTop = recyclerLocation[1] - containerLocation[1]
            val recyclerBottom = recyclerTop + recycler.height
            val visibleTop = max(top, recyclerTop)
            val visibleBottom = min(top + reservedHeight, recyclerBottom)
            if (visibleBottom <= visibleTop) {
                overlay.visibility = View.GONE
                return
            }
            val params = overlay.layoutParams as? ViewGroup.MarginLayoutParams ?: return
            params.width = ViewGroup.LayoutParams.MATCH_PARENT
            params.height = visibleBottom - visibleTop
            params.leftMargin = 0
            params.topMargin = visibleTop
            overlay.layoutParams = params
            val cardParams = cardView?.layoutParams as? FrameLayout.LayoutParams
            if (cardParams != null && cardParams.topMargin != top - visibleTop) {
                cardParams.topMargin = top - visibleTop
                cardView?.layoutParams = cardParams
            }
            overlay.visibility = View.VISIBLE
            overlay.bringToFront()
            if (!loggedPositioned) {
                loggedPositioned = true
                ModuleLog.i(displayName, "profile section positioned below common header")
            }
        }

        private fun setHeaderSpace(view: View) {
            restoreHeaderSpace()
            val params = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
            header = view
            originalBottomMargin = params.bottomMargin
            params.bottomMargin = originalBottomMargin + reservedHeight
            view.layoutParams = params
        }

        private fun restoreHeaderSpace() {
            val old = header ?: return
            val params = old.layoutParams as? ViewGroup.MarginLayoutParams
            if (params != null) {
                params.bottomMargin = originalBottomMargin
                old.layoutParams = params
            }
            header = null
            originalBottomMargin = 0
        }

        private fun findHeader(): View? {
            val count = recycler.childCount
            for (index in 0 until count) {
                val child = recycler.getChildAt(index)
                val position = ReflectUtil.invoke(recycler,
                    ReflectUtil.findMethod(recycler.javaClass, "getChildAdapterPosition", View::class.java), child) as? Int ?: continue
                if (position != 0) continue
                val holder = ReflectUtil.invoke(recycler,
                    ReflectUtil.findMethod(recycler.javaClass, "getChildViewHolder", View::class.java), child) ?: continue
                val itemType = ReflectUtil.invoke(holder, ReflectUtil.findMethod(holder.javaClass, "getItemViewType")) as? Int ?: continue
                val profile = contract ?: return null
                if (AuthorProfileLayoutPolicy.isProfileHeader(position, itemType, holder.javaClass.name, profile.headerHolder)) return child
            }
            return null
        }

        private fun buildCard(content: AuthorProfileContent): View {
            val colors = UiKit.colors(activity)
            // Resource IDs belong to the module APK, not to the host Activity's Resources.
            val moduleContext = try {
                activity.createPackageContext("com.heihun.pixivplus", android.content.Context.CONTEXT_IGNORE_SECURITY)
            } catch (t: Throwable) {
                ModuleLog.w(displayName, "module icon resources unavailable (${t.javaClass.simpleName}); using system icons")
                null
            }
            val scroll = HorizontalScrollView(activity).apply {
                isHorizontalScrollBarEnabled = false
                clipToPadding = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(UiKit.dp(activity, 16), UiKit.dp(activity, 4), UiKit.dp(activity, 16), UiKit.dp(activity, 4))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            }
            val links = content.links
            if (links.isNotEmpty()) {
                for (link in links) {
                    val button = FrameLayout(activity).apply {
                        val ripple = ColorStateList.valueOf(Color.argb(
                            32,
                            Color.red(colors.onSurfaceVariant),
                            Color.green(colors.onSurfaceVariant),
                            Color.blue(colors.onSurfaceVariant)
                        ))
                        val mask = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(Color.WHITE)
                        }
                        background = RippleDrawable(ripple, null, mask)
                        isFocusable = true
                        isClickable = true
                        contentDescription = "${displayLabel(link)}: ${link.url}"
                        setOnClickListener { open(link) }
                    }
                    val icon = ImageView(activity).apply {
                        val drawable = try { moduleContext?.getDrawable(iconResourceFor(link)) }
                            catch (t: Throwable) {
                                ModuleLog.w(displayName, "profile icon unavailable (${t.javaClass.simpleName}); using system icon")
                                null
                            }
                        setImageDrawable(drawable ?: activity.getDrawable(android.R.drawable.ic_menu_view))
                        imageTintList = ColorStateList.valueOf(colors.onSurfaceVariant)
                        scaleType = ImageView.ScaleType.FIT_CENTER
                    }
                    button.addView(icon, FrameLayout.LayoutParams(UiKit.dp(activity, 24), UiKit.dp(activity, 24), Gravity.CENTER))
                    row.addView(button, LinearLayout.LayoutParams(UiKit.dp(activity, 40), UiKit.dp(activity, 40)).apply {
                        marginEnd = UiKit.dp(activity, 4)
                    })
                }
            }
            scroll.addView(row)
            return scroll
        }

        private fun open(item: AuthorProfileLink) {
            val link = if (item.url.startsWith("mailto:", true)) CaptionLinks.Link(0, item.url.length, item.url, item.url)
                else CaptionLinks.fromUrl(item.url, 0, item.url.length)
            link?.let { LinkNavigator.dispatch(activity, it) }
        }

        private fun displayLabel(link: AuthorProfileLink): String = when (link.label) {
            "homepage" -> W.AUTHOR_HOMEPAGE()
            "x" -> "X"
            "fanbox" -> "Fanbox"
            "email" -> W.AUTHOR_EMAIL()
            "link" -> W.AUTHOR_EXTERNAL_LINK()
            else -> link.label
        }

        private fun iconResourceFor(link: AuthorProfileLink): Int = when (link.label.lowercase()) {
            "homepage" -> R.drawable.ic_author_service_web
            "x" -> R.drawable.ic_author_service_x
            "fanbox" -> R.drawable.ic_author_service_fanbox
            "email" -> R.drawable.ic_author_service_email
            "pawoo" -> R.drawable.ic_author_service_pawoo
            "instagram" -> R.drawable.ic_author_service_instagram
            "youtube" -> R.drawable.ic_author_service_youtube
            else -> R.drawable.ic_author_service_link
        }

        fun dispose() {
            restoreHeaderSpace()
            val observer = recycler.viewTreeObserver
            if (observer.isAlive) observer.removeOnGlobalLayoutListener(globalLayoutListener)
            (overlay.parent as? ViewGroup)?.removeView(overlay)
        }
    }

    private companion object {
        const val PROFILE_ACTIVITY = "jp.pxv.android.feature.userprofile.activity.UserProfileActivity"
        const val RECYCLER_VIEW = "androidx.recyclerview.widget.RecyclerView"
        const val USER_ID_EXTRA = "USER_ID"
        const val PROFILE_HEADER_POSITION = 0
        const val ORIGINAL_USER_EXTRA = "pixivplus_author_profile_original_user"
        const val ADAPTER_USER_FIELD_EXTRA = "pixivplus_author_profile_user_field"
    }
}

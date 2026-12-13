package com.heihun.pixivplus.ui.panel

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import com.heihun.pixivplus.core.config.AuthorBlacklistRules
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.config.RuleAppender
import com.heihun.pixivplus.core.db.AuthorProfileDao
import com.heihun.pixivplus.core.db.AuthorProfiles
import com.heihun.pixivplus.core.i18n.CommonText as C
import com.heihun.pixivplus.core.i18n.SettingsText as S
import com.heihun.pixivplus.core.media.MediaPreviewLoader
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import com.heihun.pixivplus.feature.filter.AuthorPreview
import com.heihun.pixivplus.ui.UiKit
import java.util.concurrent.Executors

/** 作者 UID 黑名单与兼容的旧名称规则；资料及头像后台读取，打开主页不解除屏蔽。 */
internal object AuthorBlacklistDialog {
    private class Cell(val row: LinearLayout, val image: ImageView, val name: TextView,
        val detail: TextView, val visit: TextView, val remove: TextView)

    fun show(activity: Activity, onChanged: () -> Unit) {
        val store = ConfigStoreRegistry.store
        val dialog = UiKit.dialog(activity, fullScreen = true)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(UiKit.colors(activity).surface)
        }
        root.addView(UiKit.dialogHeader(activity, S.AUTHOR_BLACKLIST(), null) { dialog.dismiss() })
        root.addView(UiKit.divider(activity))
        root.addView(UiKit.paragraph(activity, S.AUTHOR_BLACKLIST_HINT()))
        var closed = false
        var search = ""
        var entries = AuthorBlacklistRules.entries(store.get(ConfigKeys.FILTER_AUTHORS))
        var visible = entries
        var profiles = emptyMap<Long, AuthorProfileDao.Profile>()
        val workers = Executors.newFixedThreadPool(2) { Thread(it, "plp-blacklist").apply { isDaemon = true } }
        val images = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount
        }
        val pending = HashSet<String>()
        val failed = HashSet<String>()
        val list = ListView(activity).apply {
            divider = null
            setPadding(UiKit.dp(activity, 8), 0, UiKit.dp(activity, 8), 0)
        }
        val empty = UiKit.paragraph(activity, S.AUTHOR_BLACKLIST_EMPTY()).apply { gravity = Gravity.CENTER }
        lateinit var adapter: BaseAdapter
        fun filter() {
            if (closed || activity.isFinishing || activity.isDestroyed) return
            visible = entries.filter { entry ->
                val profile = entry.authorId?.let { profiles[it] }
                search.isBlank() || listOfNotNull(entry.rule, profile?.name, profile?.account).any { it.contains(search, true) }
            }
            empty.text = if (entries.isEmpty()) S.AUTHOR_BLACKLIST_EMPTY() else S.AUTHOR_BLACKLIST_NO_RESULTS()
            adapter.notifyDataSetChanged()
        }
        var generation = 0
        fun reload() {
            if (closed || activity.isFinishing || activity.isDestroyed) return
            entries = AuthorBlacklistRules.entries(store.get(ConfigKeys.FILTER_AUTHORS))
            filter()
            val request = ++generation
            val ids = entries.mapNotNull { it.authorId }
            try { workers.execute {
                val loaded = AuthorProfiles.query(ids)
                activity.runOnUiThread {
                    if (!closed && !activity.isFinishing && !activity.isDestroyed && request == generation) { profiles = loaded; filter() }
                }
            } } catch (_: java.util.concurrent.RejectedExecutionException) { }
        }
        fun visit(entry: AuthorBlacklistRules.Entry) {
            if (closed || activity.isFinishing || activity.isDestroyed) return
            val id = entry.authorId ?: return
            if (AuthorBlacklistRules.entries(store.get(ConfigKeys.FILTER_AUTHORS)).none { it.rule == entry.rule }) {
                reload(); return
            }
            if (AuthorPreview.open(activity, id)) dialog.dismiss()
            else Toast.makeText(activity, S.AUTHOR_BLACKLIST_OPEN_FAILED(), Toast.LENGTH_LONG).show()
        }
        adapter = object : BaseAdapter() {
            override fun getCount() = visible.size
            override fun getItem(position: Int) = visible[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val entry = getItem(position)
                val cell = convertView?.tag as? Cell ?: run {
                    val row = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(UiKit.dp(activity, 8), UiKit.dp(activity, 10), UiKit.dp(activity, 8), UiKit.dp(activity, 10))
                    }
                    val image = ImageView(activity).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(UiKit.colors(activity).surfaceContainer) }
                        clipToOutline = true
                        isClickable = true
                        isFocusable = true
                    }
                    row.addView(image, LinearLayout.LayoutParams(UiKit.dp(activity, 48), UiKit.dp(activity, 48)))
                    val texts = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(UiKit.dp(activity, 12), 0, UiKit.dp(activity, 8), 0)
                    }
                    val name = TextView(activity).apply { textSize = 16f; setTextColor(UiKit.colors(activity).onSurface); isFocusable = true }
                    val detail = TextView(activity).apply { textSize = 12f; setTextColor(UiKit.colors(activity).onSurfaceVariant) }
                    texts.addView(name); texts.addView(detail)
                    row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
                    val actions = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
                    val visit = UiKit.textButton(activity, S.AUTHOR_BLACKLIST_VISIT())
                    val remove = UiKit.dangerTextButton(activity, S.AUTHOR_BLACKLIST_REMOVE())
                    actions.addView(visit); actions.addView(remove)
                    row.addView(actions)
                    Cell(row, image, name, detail, visit, remove).also { row.tag = it }
                }
                val profile = entry.authorId?.let { profiles[it] }
                cell.name.text = profile?.name ?: entry.rule
                cell.detail.text = if (entry.authorId == null) S.AUTHOR_BLACKLIST_LEGACY()
                    else S.AUTHOR_BLACKLIST_UID(entry.authorId) + profile?.account?.let { "\n@$it" }.orEmpty()
                cell.visit.visibility = if (entry.authorId == null) View.GONE else View.VISIBLE
                cell.name.isClickable = entry.authorId != null
                cell.image.isClickable = entry.authorId != null
                cell.image.contentDescription = S.AUTHOR_BLACKLIST_AVATAR(cell.name.text)
                cell.visit.setOnClickListener { visit(entry) }
                cell.name.setOnClickListener { visit(entry) }
                cell.image.setOnClickListener { visit(entry) }
                cell.remove.setOnClickListener {
                    ConfirmDialog.show(activity, S.AUTHOR_BLACKLIST_REMOVE(), S.AUTHOR_BLACKLIST_REMOVE_NOTE(cell.name.text),
                        S.AUTHOR_BLACKLIST_REMOVE(), danger = true) {
                        if (closed || activity.isFinishing || activity.isDestroyed) return@show
                        store.put(ConfigKeys.FILTER_AUTHORS, AuthorBlacklistRules.remove(store.get(ConfigKeys.FILTER_AUTHORS), entry.rule))
                        onChanged(); reload()
                    }
                }
                val url = profile?.avatarUrl
                val bitmap = url?.let { images.get(it) }
                if (bitmap != null) cell.image.setImageBitmap(bitmap)
                else cell.image.setImageResource(android.R.drawable.ic_menu_myplaces)
                if (url != null && bitmap == null && url !in failed && pending.add(url)) {
                    try { workers.execute {
                        val loaded = try { MediaPreviewLoader.load(store, url, 96) } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
                        activity.runOnUiThread {
                            pending.remove(url)
                            if (closed || activity.isFinishing || activity.isDestroyed) loaded?.recycle()
                            else {
                                if (loaded == null) failed.add(url) else images.put(url, loaded)
                                adapter.notifyDataSetChanged()
                            }
                        }
                    } } catch (_: java.util.concurrent.RejectedExecutionException) { pending.remove(url) }
                }
                return cell.row
            }
        }
        val searchField = UiKit.inputField(activity, "", S.AUTHOR_BLACKLIST_SEARCH(), singleLine = true) { search = it.trim(); filter() }
        root.addView(searchField, LinearLayout.LayoutParams(-1, -2).apply {
            marginStart = UiKit.dp(activity, 16); marginEnd = UiKit.dp(activity, 16)
        })
        root.addView(UiKit.buttonRow(activity, S.AUTHOR_BLACKLIST_ADD()) {
            add(activity) { id ->
                if (closed || activity.isFinishing || activity.isDestroyed) return@add
                val current = store.get(ConfigKeys.FILTER_AUTHORS)
                if (AuthorBlacklistRules.entries(current).none { it.authorId == id }) {
                    store.put(ConfigKeys.FILTER_AUTHORS, RuleAppender.append(current, listOf(id.toString())))
                    onChanged(); reload()
                }
            }
        })
        root.addView(UiKit.buttonRow(activity, S.AUTHOR_BLACKLIST_EDIT()) {
            FilterRuleDialog.show(activity, S.AUTHOR_BLACKLIST_EDIT(), S.SAMPLE_CREATORS(), store.get(ConfigKeys.FILTER_AUTHORS)) {
                if (closed || activity.isFinishing || activity.isDestroyed) return@show
                store.put(ConfigKeys.FILTER_AUTHORS, it); onChanged(); reload()
            }
        })
        root.addView(empty)
        root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        list.emptyView = empty
        list.adapter = adapter
        dialog.setOnDismissListener { closed = true; workers.shutdownNow(); images.evictAll(); onChanged() }
        dialog.setContentView(root)
        dialog.show()
        UiKit.styleFullScreenWindow(dialog)
        reload()
    }

    private fun add(activity: Activity, onAdd: (Long) -> Unit) {
        val dialog = UiKit.dialog(activity)
        val root = UiKit.dialogSurface(activity)
        root.addView(UiKit.dialogHeader(activity, S.AUTHOR_BLACKLIST_ADD(), null) { UiKit.dismissAnimated(dialog, root) })
        val field = UiKit.inputField(activity, "", "UID", numeric = true, onChanged = {})
        root.addView(field, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(UiKit.dp(activity, 20), UiKit.dp(activity, 16), UiKit.dp(activity, 20), UiKit.dp(activity, 16))
        })
        root.addView(UiKit.filledButtonRow(activity, C.SAVE()) {
            val id = AuthorBlacklistRules.id(field.text.toString().trim())
            if (id == null) field.error = S.AUTHOR_BLACKLIST_UID_ERROR()
            else UiKit.dismissAnimated(dialog, root) { onAdd(id) }
        })
        dialog.setContentView(root); dialog.show()
        UiKit.applyDialogWidth(dialog, 0.92f, 520); UiKit.animateDialogIn(root)
    }
}

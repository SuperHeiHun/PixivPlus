package com.heihun.pixivplus.feature.filter

import android.app.Activity
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import com.heihun.pixivplus.core.Host
import com.heihun.pixivplus.core.log.ModuleLog
import com.heihun.pixivplus.core.net.DetailFilterPolicy
import com.heihun.pixivplus.core.net.FilterRules
import com.heihun.pixivplus.core.util.ReflectUtil
import java.lang.ref.WeakReference

/** 两版均为 j 作品、k 插入作品、i 渲染项；重建方法按精确版本隔离。 */
internal object DetailListReturn {
    class Anchor(
        val recycler: WeakReference<ViewGroup>,
        val adapter: WeakReference<Any>,
        val manager: WeakReference<Any>,
        val ids: List<Long>,
        val position: Int,
        val offset: Int,
        val isSearchResults: Boolean
    )

    fun capture(source: Activity, launchList: List<*>?, workId: Long?, sourceEntity: Any? = null): Anchor? {
        val candidates = ArrayList<Anchor>()
        visit(source.window?.decorView) { view ->
            if (view !is ViewGroup || !view.isShown || !view.getGlobalVisibleRect(Rect()) || !isRecycler(view)) return@visit
            val adapter = call(view, "getAdapter") ?: return@visit
            if (!isHostAdapter(adapter)) return@visit
            val data = ReflectUtil.readField(adapter, "j") as? List<*> ?: return@visit
            // 不靠当前前台页、相似 UID 或列表内容猜来源。
            if (sourceEntity != null) {
                val targetId = FilterEntityReader.work(sourceEntity)?.id ?: return@visit
                // 搜索结果可能把实体复制/包装后再交给作品菜单；限定唯一可见列表并以 Pixiv ID 兜底关联。
                if (!DetailFilterPolicy.containsIdentity(data, sourceEntity) &&
                    !DetailFilterPolicy.containsWorkId(data, targetId) { FilterEntityReader.work(it)?.id }) return@visit
            } else if (launchList != null) {
                if (data !== launchList) return@visit
            } else if (workId == null || data.none { FilterEntityReader.work(it)?.id == workId }) return@visit
            val manager = call(view, "getLayoutManager") ?: return@visit
            if (ReflectUtil.findMethod(manager.javaClass, "scrollToPositionWithOffset", Int::class.javaPrimitiveType!!,
                    Int::class.javaPrimitiveType!!) == null) return@visit
            val rendered = ReflectUtil.readField(adapter, "i") as? List<*> ?: return@visit
            val ids = rendered.map { FilterEntityReader.work(it)?.id ?: 0L }
            val visible = (0 until view.childCount).mapNotNull { index ->
                val child = view.getChildAt(index)
                val position = call(view, "getChildAdapterPosition", arrayOf(View::class.java), child) as? Int
                    ?: return@mapNotNull null
                if (position !in ids.indices || ids[position] <= 0) null else position to child
            }.minByOrNull { it.first } ?: return@visit
            candidates.add(Anchor(WeakReference(view), WeakReference(adapter), WeakReference(manager),
                ids, visible.first, visible.second.top - view.paddingTop,
                com.heihun.pixivplus.core.net.SearchRequestPolicy.isSearchResultsActivity(source.javaClass.name)))
        }
        return candidates.singleOrNull()
    }

    fun refresh(source: Activity, anchor: Anchor, rules: FilterRules, previewAuthor: Long?) {
        val recycler = anchor.recycler.get() ?: return
        val adapter = anchor.adapter.get() ?: return
        val manager = anchor.manager.get() ?: return
        if (source.isFinishing || source.isDestroyed || !recycler.isShown ||
            call(recycler, "getAdapter") !== adapter || call(recycler, "getLayoutManager") !== manager) return
        if (call(recycler, "isComputingLayout") == true) {
            // 单次延后，不建立轮询；再次返回时重新校验实例。
            recycler.post { refreshAfterLayout(source, anchor, rules, previewAuthor) }
        } else refreshAfterLayout(source, anchor, rules, previewAuthor)
    }

    private fun refreshAfterLayout(source: Activity, anchor: Anchor, rules: FilterRules, previewAuthor: Long?) {
        val recycler = anchor.recycler.get() ?: return
        val adapter = anchor.adapter.get() ?: return
        val manager = anchor.manager.get() ?: return
        if (source.isFinishing || source.isDestroyed || !recycler.isShown ||
            call(recycler, "getAdapter") !== adapter || call(recycler, "getLayoutManager") !== manager ||
            call(recycler, "isComputingLayout") == true) return
        try {
            val dataField = ReflectUtil.findField(adapter.javaClass, "j") ?: return
            val insertField = ReflectUtil.findField(adapter.javaClass, "k") ?: return
            val renderedField = ReflectUtil.findField(adapter.javaClass, "i") ?: return
            val contract = FilterHostContract.forHost(Host.versionName, Host.versionCode) ?: return
            if (!contract.isListAdapter(adapter.javaClass)) return
            val rebuild = ReflectUtil.findMethod(adapter.javaClass, contract.rebuild) ?: return
            val notify = ReflectUtil.findMethod(adapter.javaClass, "notifyDataSetChanged") ?: return
            val oldData = ReflectUtil.readField(adapter, "j") as? List<*> ?: return
            val oldInserted = ReflectUtil.readField(adapter, "k") as? List<*> ?: return
            val oldRendered = ReflectUtil.readField(adapter, "i") ?: return
            val keep: (Any?) -> Boolean = { item ->
                FilterEntityReader.work(item)?.matches(rules, previewAuthor, anchor.isSearchResults) != true
            }
            val data = ArrayList(oldData.filter(keep))
            val inserted = ArrayList(oldInserted.filter(keep))
            if (data.size != oldData.size || inserted.size != oldInserted.size) {
                dataField.isAccessible = true; insertField.isAccessible = true; renderedField.isAccessible = true
                rebuild.isAccessible = true; notify.isAccessible = true
                try {
                    dataField.set(adapter, data)
                    insertField.set(adapter, inserted)
                    rebuild.invoke(adapter)
                } catch (t: Throwable) {
                    dataField.set(adapter, oldData); insertField.set(adapter, oldInserted); renderedField.set(adapter, oldRendered)
                    throw t
                }
                notify.invoke(adapter)
                ModuleLog.i("DetailFilter", "return list filtered: ${oldData.size} -> ${data.size}")
            }
            // 广告/插入项由宿主重建，不用作品索引代替 RecyclerView 渲染索引。
            val newIds = (ReflectUtil.readField(adapter, "i") as? List<*>).orEmpty()
                .map { FilterEntityReader.work(it)?.id ?: 0L }
            val target = DetailFilterPolicy.restoreIndex(anchor.ids, anchor.position, newIds) ?: return
            // RecyclerView 会在下一次 layout 应用此待滚动位置，避免异步旧回调再次跳动。
            call(manager, "scrollToPositionWithOffset", arrayOf(Int::class.javaPrimitiveType!!,
                Int::class.javaPrimitiveType!!), target, anchor.offset)
        } catch (t: Throwable) {
            ModuleLog.w("DetailFilter", "return list update failed; no forced reload", t)
        }
    }

    private fun isHostAdapter(value: Any): Boolean {
        return FilterHostContract.forHost(Host.versionName, Host.versionCode)?.isListAdapter(value.javaClass) == true
    }
    private fun isRecycler(view: View): Boolean {
        var type: Class<*>? = view.javaClass
        while (type != null) {
            if (type.name == "androidx.recyclerview.widget.RecyclerView") return true
            type = type.superclass
        }
        return false
    }
    private fun visit(view: View?, action: (View) -> Unit) {
        if (view == null) return
        action(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) visit(view.getChildAt(index), action)
    }
    private fun call(value: Any, name: String, types: Array<Class<*>> = emptyArray(), vararg args: Any?) =
        ReflectUtil.invoke(value, ReflectUtil.findMethod(value.javaClass, name, *types), *args)
}

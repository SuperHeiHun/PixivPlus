package com.heihun.pixivplus.ui

import android.text.Html
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.URLSpan
import android.view.View
import android.widget.TextView
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.translate.CaptionLinks
import com.heihun.pixivplus.feature.ConfigStoreRegistry
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** 仅增强指定简介控件，不更改原文本、格式、选择功能或宿主已有可点击 span。 */
internal object CaptionLinkifier {
    private data class Source(val rendered: WeakReference<CharSequence>, val text: String, val html: String)
    private val sources = WeakHashMap<TextView, Source>()

    /** 只返回该控件当前显示内容对应的来源，不使用其他页面的历史简介。 */
    fun currentSources(textView: TextView): List<String> {
        val text = textView.text ?: return emptyList()
        if (text.length > 128 * 1024) return emptyList()
        val result = arrayListOf(text.toString())
        sources[textView]?.takeIf { it.rendered.get() === text && it.text == text.toString() }
            ?.let { result.add(it.html) }
        if (text is Spanned) {
            text.getSpans(0, text.length, URLSpan::class.java).forEach { result.add(it.url) }
            text.getSpans(0, text.length, ManagedSpan::class.java).forEach { result.add(it.link.webUrl) }
        }
        return result
    }

    fun apply(textView: TextView, sourceHtml: String? = null, enabled: Boolean = true,
              color: Int = textView.linkTextColors.defaultColor, underline: Boolean = true,
              canOpen: () -> Boolean = { true }) {
        val original = textView.text ?: return
        if (original.length > 128 * 1024) return
        val text = original.toString()
        // 同名标签不代表同一份简介；宿主重新绑定文本后必须丢弃旧 href 来源。
        val htmlSource = if (sourceHtml != null) sourceHtml.takeIf { it.length <= 128 * 1024 }
            else sources[textView]?.takeIf { it.rendered.get() === original && it.text == text }?.html
        sources.remove(textView)
        val result = SpannableStringBuilder(original)
        val old = result.getSpans(0, result.length, ManagedSpan::class.java)
        for (span in old) result.removeSpan(span)
        val occupied = result.getSpans(0, result.length, ClickableSpan::class.java).map {
            CaptionLinks.Range(result.getSpanStart(it), result.getSpanEnd(it))
        }.toMutableList()
        var added = 0
        fun add(link: CaptionLinks.Link) {
            if (link.start < 0 || link.end > result.length || link.end <= link.start) return
            if (CaptionLinks.excluding(listOf(link), occupied).isEmpty()) return
            result.setSpan(ManagedSpan(link, color, underline, canOpen), link.start, link.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            occupied.add(CaptionLinks.Range(link.start, link.end))
            added++
        }
        if (enabled) {
            // 宿主会删除非 pixiv:// URLSpan。仅在解析文本与实际显示逐字相同的情况下补回 href。
            // 这样 <a href="…">点击这里</a> 不需要在界面里暴露 URL，也不会错位覆盖正文。
            if (!sourceHtml.isNullOrEmpty()) {
                val html = try { Html.fromHtml(sourceHtml, Html.FROM_HTML_MODE_LEGACY) } catch (_: Exception) { null }
                if (html != null && html.toString() == text) {
                    for (span in html.getSpans(0, html.length, URLSpan::class.java)) {
                        CaptionLinks.fromUrl(span.url, html.getSpanStart(span), html.getSpanEnd(span))?.let(::add)
                    }
                }
            }
            for (link in CaptionLinks.find(text)) add(link)
        }
        if (old.isNotEmpty() || added > 0) textView.text = result
        if (result.getSpans(0, result.length, ClickableSpan::class.java).isNotEmpty()) {
            textView.movementMethod = LinkMovementMethod.getInstance()
            textView.linksClickable = true
        }
        if (htmlSource != null) sources[textView] = Source(WeakReference(textView.text), text, htmlSource)
    }

    private class ManagedSpan(val link: CaptionLinks.Link, val color: Int, val underline: Boolean,
                              val canOpen: () -> Boolean) : ClickableSpan() {
        override fun onClick(widget: View) {
            if (!allowed()) return
            LinkNavigator.dispatch(widget.context, link, isCurrent = { allowed() })
        }

        private fun allowed(): Boolean = ConfigStoreRegistry.store.get(ConfigKeys.CAPTION_LINKS_ENABLED) && canOpen()

        override fun updateDrawState(ds: TextPaint) {
            ds.color = color
            ds.isUnderlineText = underline
        }
    }
}

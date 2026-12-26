package com.heihun.pixivplus.feature.menuorder

import android.content.Context
import com.heihun.pixivplus.core.config.ConfigKeys
import com.heihun.pixivplus.core.i18n.SettingsText as S
import com.heihun.pixivplus.core.i18n.WorkText as W

internal enum class MenuPage(val key: com.heihun.pixivplus.core.config.ConfigKey<String>) {
    ILLUST(ConfigKeys.MENU_ORDER_ILLUST), NOVEL(ConfigKeys.MENU_ORDER_NOVEL), AUTHOR(ConfigKeys.MENU_ORDER_AUTHOR);
    fun label(): String = when (this) { ILLUST -> S.MENU_PAGE_ILLUST(); NOVEL -> S.MENU_PAGE_NOVEL(); AUTHOR -> S.MENU_PAGE_AUTHOR() }
    companion object {
        fun of(activity: String): MenuPage? = when (activity) {
            "jp.pxv.android.feature.illustviewer.detail.IllustDetailSingleActivity",
            "jp.pxv.android.feature.illustviewer.detail.IllustDetailPagerActivity" -> ILLUST
            "jp.pxv.android.feature.novelviewer.noveltext.NovelTextActivity" -> NOVEL
            "jp.pxv.android.feature.userprofile.activity.UserProfileActivity" -> AUTHOR
            else -> null
        }
    }
}

internal object MenuOrderCatalog {
    data class Item(val key: String, val moduleId: Int = 0, val hostTitle: String = "", val label: () -> String) {
        fun title(context: Context): String {
            val id = if (hostTitle.isEmpty()) 0 else context.resources.getIdentifier(hostTitle, "string", "jp.pxv.android")
            return if (id != 0) context.getString(id) else label()
        }
    }
    private val mute = Item("menu_mute", hostTitle = "core_string_mute_settings") { S.MENU_NATIVE_MUTE() }
    private val hide = Item("menu_hide", hostTitle = "feature_content_hide_menu_item_title") { S.MENU_NATIVE_HIDE() }
    private val unhide = Item("menu_unhide", hostTitle = "feature_content_hide_unhide_menu_item_title") { S.MENU_NATIVE_UNHIDE() }
    private val report = Item("menu_report", hostTitle = "core_string_report_title") { S.MENU_NATIVE_REPORT() }
    private val edit = Item("menu_edit", hostTitle = "core_string_mypage_work_edit") { S.MENU_NATIVE_EDIT() }
    private val work = listOf(mute, hide, unhide, report, edit)
    private val block = listOf(
        Item("plp_block_tag", 0x00f10001) { W.MUTE_BY_TAG() },
        Item("plp_block_author", 0x00f10002) { W.MUTE_CURRENT_CREATOR() },
        Item("plp_block_title", 0x00f10003) { W.MUTE_TITLE() })
    private val caption = Item("plp_translate_caption", 0x00f30001) { W.TRANSLATE_CAPTION() }
    private val copy = Item("plp_copy_id", 0x00f70001) { W.COPY_ID() }
    private val pawchive = Item("plp_pawchive", 0x00f60001) { W.PAWCHIVE_SEARCH() }

    fun items(page: MenuPage): List<Item> = when (page) {
        MenuPage.ILLUST -> work + block + caption + listOf(
            Item("plp_translate_image", 0x00f30004) { W.IMAGE_TRANSLATE() },
            Item("plp_manga_tools", 0x00f30005) { W.MANGA_TOOLS() },
            Item("plp_save_original", 0x00f40001) { W.SAVE_ORIGINAL_IMAGES() },
            Item("plp_save_animation", 0x00f40002) { W.SAVE_GIF() },
            Item("plp_reconnect", 0x00f50001) { W.RECONNECT_NETWORK() }, pawchive, copy)
        MenuPage.NOVEL -> listOf(
            Item("menu_section", hostTitle = "feature_novelviewer_novel_chapters") { S.MENU_NATIVE_CHAPTERS() },
            Item("menu_setting", hostTitle = "feature_novelviewer_novel_settings") { S.MENU_NATIVE_SETTINGS() },
            Item("menu_save_image", hostTitle = "feature_content_illust_save") { S.MENU_NATIVE_SAVE_IMAGE() }) +
            work + block + caption + listOf(
            Item("plp_translate_novel", 0x00f30002) { W.TRANSLATE_NOVEL() },
            Item("plp_restore_novel", 0x00f30003) { W.SHOW_ORIGINAL() },
            Item("plp_save_pdf", 0x00f20001) { W.SAVE_PDF() },
            Item("plp_save_txt", 0x00f20002) { W.SAVE_TXT() }, copy)
        MenuPage.AUTHOR -> listOf(
            Item("menu_share", hostTitle = "core_string_share") { S.MENU_NATIVE_SHARE() }, mute,
            Item("menu_block", hostTitle = "feature_userprofile_block_this_account") { S.MENU_NATIVE_BLOCK() },
            Item("menu_unblock", hostTitle = "feature_userprofile_unblock_this_account") { S.MENU_NATIVE_UNBLOCK() },
            report, pawchive, copy)
    }
}

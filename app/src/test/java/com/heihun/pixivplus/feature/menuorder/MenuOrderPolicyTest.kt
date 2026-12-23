package com.heihun.pixivplus.feature.menuorder

import org.junit.Assert.*
import org.junit.Test

class MenuOrderPolicyTest {
    @Test fun `config parses valid unique stable keys with bounded input`() {
        assertEquals(listOf("menu_report", "plp_copy_id"), MenuOrderPolicy.parse(" menu_report,plp_copy_id,menu_report,../../x,,123"))
        assertEquals(100, MenuOrderPolicy.parse((0..200).joinToString(",") { "menu_$it" }).size)
    }
    @Test fun `new items append and removed unknown config is ignored`() {
        assertEquals(listOf("c", "a", "b", "new"), MenuOrderPolicy.complete("c,a,old,c", listOf("a", "b", "c", "new")))
        assertEquals(listOf("a", "b"), MenuOrderPolicy.complete("", listOf("a", "b")))
    }
    @Test fun `drag moves directly to final index and handles invalid destinations`() {
        val keys = listOf("a", "b", "c")
        assertEquals(listOf("b", "c", "a"), MenuOrderPolicy.moveTo(keys, "a", 2))
        assertEquals(listOf("c", "a", "b"), MenuOrderPolicy.moveTo(keys, "c", 0))
        assertEquals(listOf("a", "c", "b"), MenuOrderPolicy.moveTo(keys, "b", 2))
        assertEquals(keys, MenuOrderPolicy.moveTo(keys, "a", -1))
        assertEquals(keys, MenuOrderPolicy.moveTo(keys, "c", 3))
        assertEquals(keys, MenuOrderPolicy.moveTo(keys, "missing", 1))
        assertEquals(keys, MenuOrderPolicy.moveTo(keys, "b", 1))
        assertEquals(emptyList<String>(), MenuOrderPolicy.moveTo(emptyList(), "a", 0))
        assertEquals(listOf("a"), MenuOrderPolicy.moveTo(listOf("a"), "a", 0))
    }
    @Test fun `drag in either direction preserves keys and supports subsequent moves`() {
        val keys = listOf("a", "b", "c", "d", "e")
        for (from in keys.indices) for (to in keys.indices) {
            val moved = MenuOrderPolicy.moveTo(keys, keys[from], to)
            assertEquals(keys[from], moved[to])
            assertEquals(keys.filter { it != keys[from] }, moved.filter { it != keys[from] })
            assertEquals(keys, MenuOrderPolicy.moveTo(moved, keys[from], from))
        }
    }
    private class Item(val key: String, val action: Boolean = false, val visible: Boolean = true)
    @Test fun `reorder retains identical items hidden flags and action slots`() {
        val share = Item("share", action = true)
        val a = Item("a")
        val b = Item("b", visible = false)
        val c = Item("c")
        val items = listOf(share, a, b, c)
        val sorted = MenuOrderPolicy.reorder(items, { it.key }, { !it.action }, listOf("c", "b", "a"))
        assertSame(share, sorted[0]); assertSame(c, sorted[1]); assertSame(b, sorted[2]); assertSame(a, sorted[3])
        assertFalse(sorted[2].visible)
    }
    @Test fun `missing conditional items do not block rank and unknown items retain order`() {
        val items = listOf(Item("unknown1"), Item("a"), Item("unknown2"), Item("b"))
        assertEquals(listOf("b", "a", "unknown1", "unknown2"),
            MenuOrderPolicy.reorder(items, { it.key }, { true }, listOf("b", "missing", "a")).map { it.key })
    }
    @Test fun `page configuration keys and item sets are independent`() {
        assertEquals(3, MenuPage.entries.map { it.key.name }.toSet().size)
        for (page in MenuPage.entries) {
            val items = MenuOrderCatalog.items(page)
            assertEquals(items.size, items.map { it.key }.toSet().size)
            assertTrue(items.any { it.key == "menu_report" })
            assertTrue(items.any { it.key == "plp_copy_id" })
        }
        assertFalse(MenuOrderCatalog.items(MenuPage.AUTHOR).any { it.key == "plp_save_pdf" })
        assertNull(MenuPage.of("jp.pxv.android.feature.illustviewer.fullscreen.FullScreenImageActivity"))
    }
}

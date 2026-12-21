package com.ptu.campus

import com.ptu.campus.ui.v2.V2ServicePinning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 服务页编辑（全部服务两行四列 / 快捷查询）的顺序与边界逻辑。
 *
 * 这类逻辑一旦出错，用户看到的是「拖完保存、重开又变回原样」或者「第二行的入口跑到第一行去了」。
 * 界面层很难测，所以这里只测纯函数：顺序保真、第二行拖到第一行、拖出网格、去重、超限截断、胖乖迁移、空列表回默认。
 * 所有用例都传 `known` / `defaults` 参数，JVM 上完全不初始化 `V2Catalog`（它依赖 Compose 的 Color / ImageVector）。
 */
class V2ServicePinningTest {

    private val knownIds = setOf(
        "library", "jw", "rooms", "campusnet", "express", "cpdaily", "perfectcampus",
        "pangguai", "youxi", "grades", "ykt", "health", "about",
    )
    private val known: (String) -> Boolean = { it in knownIds }

    private val quickPoolIds = setOf("cpdaily-check", "energy", "youxi-query", "laundry", "grades", "ykt")
    private val quickKnown: (String) -> Boolean = { it in quickPoolIds }

    private val eight = listOf(
        "library", "jw", "rooms", "campusnet",
        "express", "cpdaily", "perfectcampus", "youxi",
    )

    private val quickDefaults = listOf("cpdaily-check", "energy", "youxi-query", "laundry")

    @Test
    fun normalizeKeepsUserOrderInsteadOfCatalogOrder() {
        // 用户把「悠洗」拖到第一行第一格，保存后必须还在第一位。
        val userOrder = listOf("youxi", "jw", "rooms", "campusnet", "express", "cpdaily", "perfectcampus", "library")
        assertEquals(userOrder, V2ServicePinning.normalizePinned(userOrder, known, eight))
    }

    @Test
    fun moveItemBringsSecondRowItemIntoFirstRow() {
        // 第二行第 1 格（整体下标 4，快递）拖到第一行第 2 格（下标 1）。
        val moved = V2ServicePinning.moveItem(eight, 4, 1)
        assertEquals(
            listOf("library", "express", "jw", "rooms", "campusnet", "cpdaily", "perfectcampus", "youxi"),
            moved,
        )
        assertEquals(8, moved.size)
    }

    @Test
    fun moveItemIsBoundarySafe() {
        assertEquals(eight, V2ServicePinning.moveItem(eight, -1, 2))
        assertEquals(eight, V2ServicePinning.moveItem(eight, 0, 8))
        assertEquals(eight, V2ServicePinning.moveItem(eight, 3, 3))
        assertEquals(emptyList<String>(), V2ServicePinning.moveItem(emptyList(), 0, 1))
    }

    @Test
    fun dragOutOfGridRemovesItem() {
        val removed = V2ServicePinning.remove(eight, "express")
        assertEquals(7, removed.size)
        // 后面的格子整体左移：第二行第 2 格变成原来的第 3 格。
        assertEquals("campusnet", removed[3])
        assertEquals("cpdaily", removed[4])
        // 移除不存在的 id 是空操作。
        assertEquals(removed, V2ServicePinning.remove(removed, "about"))
    }

    @Test
    fun insertAtIgnoresDuplicatesAndKeepsOrder() {
        // 从「可选入口」里点回快递：应插到指定位置而不是追加到末尾。
        val seven = V2ServicePinning.remove(eight, "express")
        assertEquals(eight, V2ServicePinning.insertAt(seven, "express", 4, MAX_PINNED))
        // 已在列表里的 id 再插入 = 移动到新位置，不会出现两份。
        val moved = V2ServicePinning.insertAt(eight, "youxi", 0, MAX_PINNED)
        assertEquals(
            listOf("youxi", "library", "jw", "rooms", "campusnet", "express", "cpdaily", "perfectcampus"),
            moved,
        )
        assertEquals(8, moved.size)
    }

    @Test
    fun insertAtClampsIndexAndTruncatesToMax() {
        // 越界下标被夹住：超出末尾且列表未满时放到末尾。
        assertEquals(listOf("library", "grades"), V2ServicePinning.insertAt(listOf("library"), "grades", 99, MAX_PINNED))
        assertEquals(listOf("grades", "library"), V2ServicePinning.insertAt(listOf("library"), "grades", -5, MAX_PINNED))
        // 列表已满时插入必然截断：被挤掉的是末尾那一项，新项落在请求的位置。
        val over = V2ServicePinning.insertAt(eight, "grades", 0, MAX_PINNED)
        assertEquals(MAX_PINNED, over.size)
        assertEquals("grades", over[0])
        assertEquals("perfectcampus", over[7])
    }

    @Test
    fun pangguaiMigratesToYouxiInPlace() {
        // 老版本盘上的顺序：胖乖在第 5 格，没有悠洗。
        val old = listOf("library", "jw", "rooms", "campusnet", "pangguai", "cpdaily", "perfectcampus", "express")
        val normalized = V2ServicePinning.normalizePinned(old, known, eight)
        assertEquals(4, normalized.indexOf("youxi"))
        assertFalse("pangguai" in normalized)
        assertEquals(old.size, normalized.size)
    }

    @Test
    fun migrationDoesNotResurrectDeletedEntry() {
        // 用户主动删掉了悠洗、也删掉了胖乖：迁移不能再塞回来。
        val ids = listOf("library", "jw", "rooms", "campusnet")
        assertEquals(ids, V2ServicePinning.normalizePinned(ids, known, eight))
        // 胖乖已下线、悠洗在目录里：同一个 id 只保留一次，且停在悠洗原来的位置。
        val both = listOf("pangguai", "youxi", "library")
        assertEquals(listOf("youxi", "library"), V2ServicePinning.normalizePinned(both, known, eight))
    }

    @Test
    fun emptyListFallsBackToDefaults() {
        val pinned = V2ServicePinning.normalizePinned(emptyList(), known, eight)
        assertEquals(eight, pinned)
        assertEquals(MAX_PINNED, pinned.size)
    }

    @Test
    fun unknownIdsAreDroppedAndDuplicatesCollapsed() {
        assertEquals(
            listOf("library", "jw", "rooms"),
            V2ServicePinning.normalizePinned(listOf("library", "library", "nope", "jw", " ", "jw", "rooms"), known, eight),
        )
        // 超过 8 个：只保留前 8 个，后面的退回「更多服务」。
        val many = listOf(
            "library", "jw", "rooms", "campusnet", "express",
            "cpdaily", "perfectcampus", "youxi", "grades", "ykt",
        )
        val cut = V2ServicePinning.normalizePinned(many, { true }, eight)
        assertEquals(MAX_PINNED, cut.size)
        assertFalse("grades" in cut)
        assertFalse("ykt" in cut)
    }

    @Test
    fun quickListKeepsOrderAndCapsAtFour() {
        val mine = listOf("grades", "energy", "cpdaily-check")
        assertEquals(mine, V2ServicePinning.normalizeQuick(mine, quickKnown, quickDefaults))
        // 第 5 项被截掉。
        val full = listOf("grades", "ykt", "energy", "cpdaily-check", "youxi-query")
        val kept = V2ServicePinning.normalizeQuick(full, quickKnown, quickDefaults)
        assertEquals(MAX_QUICK, kept.size)
        assertEquals(listOf("grades", "ykt", "energy", "cpdaily-check"), kept)
        // 不在候选池里的 id 直接丢弃。
        assertEquals(
            listOf("grades"),
            V2ServicePinning.normalizeQuick(listOf("grades", "library"), quickKnown, quickDefaults),
        )
    }

    @Test
    fun quickEmptyFallsBackToDefaultFour() {
        val fallback = V2ServicePinning.normalizeQuick(emptyList(), quickKnown, quickDefaults)
        assertEquals(quickDefaults, fallback)
        assertEquals(MAX_QUICK, fallback.size)
    }

    @Test
    fun quickReorderReusesSamePrimitives() {
        val quick = listOf("cpdaily-check", "energy", "youxi-query", "laundry")
        // 把末项拖到首位。
        val moved = V2ServicePinning.moveItem(quick, 3, 0)
        assertEquals(listOf("laundry", "cpdaily-check", "energy", "youxi-query"), moved)
        // 拖出列表即移除，再从候选池插回原位。
        val removed = V2ServicePinning.remove(moved, "energy")
        assertEquals(listOf("laundry", "cpdaily-check", "youxi-query"), removed)
        val restored = V2ServicePinning.insertAt(removed, "energy", 2, MAX_QUICK)
        assertEquals(moved, restored)
        assertTrue("laundry" in restored)
    }

    private companion object {
        /** 与生产常量同值（SVC_MAX_PINNED / SVC_MAX_QUICK），写死一份让单测不依赖 Compose。 */
        const val MAX_PINNED = 8
        const val MAX_QUICK = 4
    }
}

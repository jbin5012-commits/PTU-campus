package com.ptu.campus.ui.v2

import android.content.Context

/**
 * 服务页「全部服务 / 快捷查询」的固定清单：存取、顺序保真与拖拽用的纯逻辑。
 *
 * 与 [V2ServicesPage] 里旧的 `loadPinned / savePinned` 读同一套 SharedPreferences 与同一个键，
 * 所以升级后老用户已经排好的顺序不会丢；区别只有两点：
 * 1. 保存时按「用户实际顺序」写回，而不是按 [V2Catalog.all] 的目录顺序重排（旧实现会把拖拽结果打散）；
 * 2. 位置最多 [SVC_MAX_PINNED] 个，超出的入口退回「更多服务」。
 *
 * 本文件的逻辑不读取任何缓存状态，也不缓存，因此同一进程内改完立刻再读就能拿到新值。
 * [V2ServicePinning] 里的每个函数都是纯函数，单元测试直接调用即可。
 */
internal const val SVC_PREFS = "ptu_v2_prefs"

/** 与旧实现同名同值，老用户的固定清单可以直接读回。 */
internal const val SVC_KEY_PINNED = "pinned_services"

/** 这一组是新增的：老版本没有「快捷查询」自定义，读不到时回默认四项。 */
internal const val SVC_KEY_QUICK = "quick_services"

/** 「全部服务」两行四列，8 格封顶。 */
internal const val SVC_MAX_PINNED = 8

/** 「快捷查询」一行四项封顶。 */
internal const val SVC_MAX_QUICK = 4

/** 胖乖那一格在悠洗上线后改用悠洗顶替的旧 id。 */
internal const val SVC_ID_PANGGUAI = "pangguai"

/** 顶替胖乖的入口 id。 */
internal const val SVC_ID_YOUXI = "youxi"

/** 胖乖与悠洗合并后的唯一入口 id（「洗衣房」）。 */
internal const val SVC_ID_LAUNDRY = "laundry"

private fun readIdList(ctx: Context, key: String): List<String>? {
    val raw = ctx.getSharedPreferences(SVC_PREFS, Context.MODE_PRIVATE).getString(key, null) ?: return null
    return raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
}

private fun writeIdList(ctx: Context, key: String, ids: List<String>) {
    ctx.getSharedPreferences(SVC_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putString(key, ids.joinToString(","))
        .apply()
}

/**
 * 读「全部服务」：迁移胖乖→悠洗、去重、截断到 8；盘上没有记录（或记录全失效）时回默认八项。
 * 返回的 id 顺序就是网格顺序（前 4 个第一行、后 4 个第二行）。
 */
internal fun loadPinnedIds(ctx: Context): List<String> = normalizePinnedIds(readIdList(ctx, SVC_KEY_PINNED).orEmpty())

/** 写「全部服务」：按调用方给的顺序原样落盘（同样先去重、截断），不要在这里按目录排序。 */
internal fun savePinnedIds(ctx: Context, ids: List<String>) {
    writeIdList(ctx, SVC_KEY_PINNED, normalizePinnedIds(ids))
}

/** 读「快捷查询」：默认 [V2Catalog.quick] 的四项，顺序即列表顺序。 */
internal fun loadQuickIds(ctx: Context): List<String> = normalizeQuickIds(readIdList(ctx, SVC_KEY_QUICK).orEmpty())

/** 写「快捷查询」：保持用户拖出来的顺序。 */
internal fun saveQuickIds(ctx: Context, ids: List<String>) {
    writeIdList(ctx, SVC_KEY_QUICK, normalizeQuickIds(ids))
}

/**
 * 能进「快捷查询」的候选池：默认四项 + 几个高频查询入口。
 * 用 `listOfNotNull` 取，目录里改了 id 也只会少一项，不会崩。
 */
internal fun quickPool(): List<V2Service> = buildList {
    addAll(V2Catalog.quick)
    addAll(
        listOfNotNull(
            V2Catalog.byId("cpdaily-check"),
            V2Catalog.byId("energy"),
            V2Catalog.byId("youxi-query"),
            V2Catalog.byId("laundry"),
            V2Catalog.byId("grades"),
            V2Catalog.byId("ykt"),
            V2Catalog.byId("express"),
            V2Catalog.byId("library"),
            V2Catalog.byId("campusnet"),
            V2Catalog.byId("rooms"),
            V2Catalog.byId("health"),
            V2Catalog.byId("calendar"),
        ),
    )
}.distinctBy { it.id }

/** 默认「全部服务」：目录里两行四列的八项。 */
internal fun defaultPinnedIds(): List<String> = V2Catalog.primary.map { it.id }

/** 默认「快捷查询」：目录里给出的四项。 */
internal fun defaultQuickIds(): List<String> = V2Catalog.quick.map { it.id }

/**
 * 固定清单的纯逻辑。所有函数都不依赖 Compose、Context 或目录里的图形对象，
 * 只在 [normalizePinned] / [normalizeQuick] 里通过 [V2Catalog.byId] 查 id 是否还存在；
 * 需要完全脱离目录做校验时用带 `known` 参数的重载。
 */
internal object V2ServicePinning {

    /**
     * 把 [from] 位置的元素挪到 [to] 位置。
     * 越界（from/to 不在 `0 until size`）时原样返回，调用方不必先自己判边界。
     */
    fun moveItem(ids: List<String>, from: Int, to: Int): List<String> {
        if (ids.isEmpty()) return ids
        if (from !in ids.indices || to !in ids.indices) return ids
        if (from == to) return ids
        return ArrayList<String>(ids.size).apply {
            addAll(ids)
            val item = removeAt(from)
            add(to, item)
        }
    }

    /**
     * 把 [id] 放到 [index]；已经存在时先摘掉再插入（拖动 = 删 + 插，不会出现两份）。
     * [index] 会被夹到 `0..size`，结果截断到 [max]。
     */
    fun insertAt(ids: List<String>, id: String, index: Int, max: Int = SVC_MAX_PINNED): List<String> {
        if (id.isBlank() || max <= 0) return ids
        val list = ids.toMutableList()
        list.remove(id)
        val at = index.coerceIn(0, list.size.coerceAtMost(max - 1))
        list.add(at, id)
        return if (list.size > max) list.subList(0, max).toList() else list.toList()
    }

    /** 移除 [id]；不存在时原样返回。 */
    fun remove(ids: List<String>, id: String): List<String> {
        if (id !in ids) return ids
        return ids.filter { it != id }
    }

    /** 只保留 [known] 认为存在的 id、去重、按原顺序截断到 [max]。 */
    fun sanitize(ids: List<String>, max: Int, known: (String) -> Boolean): List<String> =
        ids.map { it.trim() }
            .filter { it.isNotEmpty() }
            .filter(known)
            .distinct()
            .take(max)

    /** 胖乖→悠洗：无论旧 id 是否已被目录移除，都换到新 id（随后由 [sanitize] 校验去重）。 */
    private fun replaceLegacy(ids: List<String>, from: String, to: String): List<String> =
        if (from !in ids) ids else ids.map { if (it == from) to else it }

    /**
     * 「全部服务」：迁移胖乖→悠洗 → 只留目录里存在的 id → 去重 → 截断 8；空则回默认八项。
     *
     * 目录与默认值都由调用方传入（界面层传 `V2Catalog.primary` / `V2Catalog.all()`），
     * 这样单测可以只给纯 Kotlin 数据，JVM 上完全不碰 Compose 的 Color / ImageVector。
     */
    fun normalizePinned(ids: List<String>, known: (String) -> Boolean, defaults: List<String>): List<String> {
        // 胖乖已经下线、悠洗在目录里：不看旧 id 是否还在目录中，先原位换掉，再交给 sanitize 校验。
        val migrated = replaceLegacy(ids, SVC_ID_PANGGUAI, SVC_ID_YOUXI)
        val clean = sanitize(migrated, SVC_MAX_PINNED, known)
        return clean.ifEmpty { sanitize(defaults, SVC_MAX_PINNED, known) }
    }

    /** 「快捷查询」：只留候选池里存在的 id、去重、截断 4；空则回默认四项。 */
    fun normalizeQuick(ids: List<String>, known: (String) -> Boolean, defaults: List<String>): List<String> {
        val clean = sanitize(ids, SVC_MAX_QUICK, known)
        return clean.ifEmpty { sanitize(defaults, SVC_MAX_QUICK, known) }
    }
}

// ---- 带目录的便捷重载：界面层与 SharedPreferences 走这里 ----

/** 「全部服务」的规范化（目录取 [V2Catalog]，默认取 [V2Catalog.primary]）。 */
internal fun normalizePinnedIds(ids: List<String>): List<String> {
    val known = buildSet {
        V2Catalog.all().forEach { add(it.id) }
        add(SVC_ID_YOUXI)
        add(SVC_ID_PANGGUAI)
        add(SVC_ID_LAUNDRY)
    }
    // 两级迁移：老版本存 pangguai，上一版存 youxi，这一版统一收进「洗衣房」。
    // 迁移放在目录包装层而不是 [V2ServicePinning.normalizePinned]，那边只认「胖乖→悠洗」这一跳，
    // 保持纯函数与既有单测的语义不变。
    return V2ServicePinning.normalizePinned(ids, { it in known }, defaultPinnedIds())
        .map { if (it == SVC_ID_PANGGUAI || it == SVC_ID_YOUXI) SVC_ID_LAUNDRY else it }
        .distinct()
        .take(SVC_MAX_PINNED)
        .ifEmpty { defaultPinnedIds() }
}

/** 「快捷查询」的规范化（候选池取 [quickPool]，默认取 [V2Catalog.quick]）。 */
internal fun normalizeQuickIds(ids: List<String>): List<String> {
    val known = quickPool().mapTo(mutableSetOf()) { it.id }
    return V2ServicePinning.normalizeQuick(ids, { it in known }, defaultQuickIds())
}

/** 与目录无关的形态校验：去空白、去空串、去重、截断；不查 id 是否还存在。 */
internal fun sanitizeIds(ids: List<String>, max: Int): List<String> =
    ids.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(max)

/** 编辑对话框内即时去重/截断：保存前不依赖目录，避免把已下线的 id 悄悄删掉。 */
internal fun normalizePinnedDraft(ids: List<String>): List<String> = sanitizeIds(ids, SVC_MAX_PINNED)

/** 「快捷查询」对话框内的即时去重/截断。 */
internal fun normalizeQuickDraft(ids: List<String>): List<String> = sanitizeIds(ids, SVC_MAX_QUICK)

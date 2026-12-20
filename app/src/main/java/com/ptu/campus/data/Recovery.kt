package com.ptu.campus.data

/**
 * 整库 JSON 的容错读取（v1.7.0）。
 *
 * 存储仍是 SharedPreferences 里的一份 JSON：本对象只处理「这份文本读不出来」的情况，
 * 不改变写入路径。三件事：
 * 1. 正常解析失败时先尝试修文本（被系统截断、尾部多了字节、括号没写完），修好就用；
 * 2. 修不好不算成功，交给 [Repository] 去隔离坏快照并回退到上一份可用副本；
 * 3. 数组里个别坏行由 [Codec.fromJson] 逐条跳过，不再让一行脏数据废掉整个库。
 *
 * 纯 Kotlin + org.json，不依赖 Android，便于 JVM 单测覆盖。
 */
object Recovery {

    sealed interface Load {
        /** 读成功；[repaired] 为真表示原文损坏、用了修复后的文本。 */
        data class Ok(val data: AppData, val repaired: Boolean) : Load

        /** 原文无法恢复，调用方应隔离并改用副本或空库，绝不能直接覆盖用户数据。 */
        data class Corrupt(val reason: String) : Load
    }

    /** 单份快照的文本上限，避免畸形文件一次撑爆内存。 */
    private const val MAX_REPAIR_CHARS = 32 * 1024 * 1024

    fun decode(raw: String?): Load {
        if (raw.isNullOrBlank()) return Load.Corrupt("快照为空")
        if (raw.length > MAX_REPAIR_CHARS) return Load.Corrupt("快照过大")
        runCatching { Codec.fromJson(raw) }.getOrNull()?.let { return Load.Ok(it, repaired = false) }
        val fixed = repairText(raw) ?: return Load.Corrupt("JSON 结构损坏且无法修复")
        return runCatching { Codec.fromJson(fixed) }.fold(
            onSuccess = { Load.Ok(it, repaired = true) },
            onFailure = { Load.Corrupt(it.message ?: "JSON 结构损坏") },
        )
    }

    /**
     * 修一份被写坏的 JSON 文本：去掉 BOM / NUL、丢掉顶层对象之后的垃圾字节、
     * 去掉紧挨着右括号的逗号 / 冒号、补齐没写完的括号。
     * 返回 null 表示伤到无法在文本层面修复（不以 `{` 开头或字符串被截断）。
     */
    fun repairText(raw: String): String? {
        val text = raw.trim('\u0000', '\uFEFF', ' ', '\t', '\r', '\n')
        if (!text.startsWith("{")) return null
        val out = StringBuilder(text.length + 16)
        var depth = 0
        var inString = false
        var escaped = false
        var closed = false
        for (ch in text) {
            out.append(ch)
            if (inString) {
                when {
                    escaped -> escaped = false
                    ch == '\\' -> escaped = true
                    ch == '"' -> inString = false
                }
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{', '[' -> depth++
                '}', ']' -> {
                    depth--
                    if (depth == 0) {
                        closed = true
                        break
                    }
                }
            }
        }
        if (inString) return null // 字符串被截断，内容不可信
        if (closed) return out.toString()
        // 截断在中间：丢掉半个数值 / 半个键值对，再按栈补齐括号。
        while (out.isNotEmpty() && (out.last() == ',' || out.last() == ':')) out.deleteAt(out.length - 1)
        val stack = StringBuilder()
        var inStr = false
        var esc = false
        for (ch in out) {
            if (inStr) {
                when {
                    esc -> esc = false
                    ch == '\\' -> esc = true
                    ch == '"' -> inStr = false
                }
                continue
            }
            when (ch) {
                '"' -> inStr = true
                '{' -> stack.append('}')
                '[' -> stack.append(']')
                '}', ']' -> if (stack.isNotEmpty()) stack.deleteAt(stack.length - 1)
            }
        }
        if (stack.isEmpty()) return null
        while (stack.isNotEmpty()) out.append(stack.last()).also { stack.deleteAt(stack.length - 1) }
        return out.toString()
    }

    /**
     * 上一份副本是否还能用（主快照写坏时兜底）。
     * 只接受完整可解析的副本：副本本来是上一次成功写入的内容，需要靠「修」才能读的副本
     * 很可能已经丢了半张课表，宁可回到空库也不拿它顶替。
     */
    fun reusable(raw: String?): AppData? {
        if (raw.isNullOrBlank()) return null
        return runCatching { Codec.fromJson(raw) }.getOrNull()
    }
}

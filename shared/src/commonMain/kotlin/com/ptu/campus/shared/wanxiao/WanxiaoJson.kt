package com.ptu.campus.shared.wanxiao

/**
 * 宽松 JSON 读取（完美校园的响应不算规范）：
 * - 允许对象内出现重复键（`getusedetail` 的 dayuselist 元素带两个 "status"），按顺序全部保留；
 * - 数字统一按 Double 返回，需要原样字符串时用 [JsonValue.raw]；
 * - 解析失败抛 [IllegalArgumentException]（Kotlin/Native 上 `error()` 产生 IllegalStateException，
 *   这里统一成 IllegalArgumentException，便于 iOS 侧按 `WanxiaoError.json` 翻译）。
 *
 * 值是 String / Double / Boolean / null / List<Any?> / [JsonObject]（[JsonValue.raw] 保留数字原文，
 * 避免 outid 之类的长数字在 Double 往返中丢精度）。
 */
sealed class JsonValue {
    data class Str(val value: String) : JsonValue()
    data class Num(val value: Double, val raw: String) : JsonValue()
    data class Bool(val value: Boolean) : JsonValue()
    object Null : JsonValue()
    data class Arr(val items: List<JsonValue>) : JsonValue()
    data class Obj(val entries: List<Pair<String, JsonValue>>) : JsonValue() {
        /** 取最后一个同名键（与 org.json 的「后者覆盖」一致）。 */
        fun get(key: String): JsonValue? {
            for (i in entries.indices.reversed()) {
                if (entries[i].first == key) return entries[i].second
            }
            return null
        }

        fun str(key: String): String = when (val v = get(key)) {
            null, is JsonValue.Null -> ""
            is JsonValue.Str -> v.value
            is JsonValue.Num -> v.raw
            is JsonValue.Bool -> v.value.toString()
            else -> ""
        }

        fun double(key: String): Double = when (val v = get(key)) {
            is JsonValue.Num -> v.value
            is JsonValue.Str -> v.value.trim().toDoubleOrNull() ?: 0.0
            is JsonValue.Bool -> if (v.value) 1.0 else 0.0
            else -> 0.0
        }

        fun int(key: String): Int = double(key).toInt()

        /** 布尔判定；键不存在或类型不认识时返回 [default]（信封缺 result_ 时不能误判为失败）。 */
        fun bool(key: String, default: Boolean = false): Boolean = when (val v = get(key)) {
            is JsonValue.Bool -> v.value
            is JsonValue.Str -> v.value.trim().equals("true", true) || v.value.trim() == "1"
            is JsonValue.Num -> v.value != 0.0
            else -> default
        }

        fun obj(key: String): JsonValue.Obj? = get(key) as? JsonValue.Obj

        fun arr(key: String): List<JsonValue> = (get(key) as? JsonValue.Arr)?.items ?: emptyList()

        fun objs(key: String): List<JsonValue.Obj> = arr(key).filterIsInstance<JsonValue.Obj>()

        fun has(key: String): Boolean = get(key) != null

        fun isNullish(key: String): Boolean {
            val v = get(key) ?: return true
            return v is JsonValue.Null
        }
    }
}

object JsonValueLite {
    fun parse(text: String): JsonValue = Parser(text).parseDocument()

    /** 解析失败返回 null（供「可能是 JSON 也可能是 HTML」的响应使用）。 */
    fun parseOrNull(text: String): JsonValue? = try {
        parse(text)
    } catch (e: IllegalArgumentException) {
        null
    }

    fun quote(text: String): String {
        val sb = StringBuilder(text.length + 2)
        sb.append('"')
        for (ch in text) {
            when {
                ch == '"' -> sb.append("\\\"")
                ch == '\\' -> sb.append("\\\\")
                ch == '\n' -> sb.append("\\n")
                ch == '\r' -> sb.append("\\r")
                ch == '\t' -> sb.append("\\t")
                ch < ' ' -> sb.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                else -> sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }

    private class Parser(private val text: String) {
        private var pos = 0

        fun parseDocument(): JsonValue {
            val v = readValue()
            skipWhitespace()
            if (pos < text.length) fail("JSON 尾部有多余内容")
            return v
        }

        private fun fail(message: String): Nothing = throw IllegalArgumentException("$message（位置 $pos）")

        private fun skipWhitespace() {
            while (pos < text.length && text[pos].isWhitespace()) pos++
        }

        private fun peek(): Char = if (pos >= text.length) '\u0000' else text[pos]

        private fun readValue(): JsonValue {
            skipWhitespace()
            if (pos >= text.length) fail("JSON 意外结束")
            return when (val c = text[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> JsonValue.Str(readString())
                't' -> readLiteral("true", JsonValue.Bool(true))
                'f' -> readLiteral("false", JsonValue.Bool(false))
                'n' -> readLiteral("null", JsonValue.Null)
                else -> if (c == '-' || c in '0'..'9') readNumber() else fail("JSON 非法字符 '$c'")
            }
        }

        private fun readLiteral(word: String, value: JsonValue): JsonValue {
            if (!text.startsWith(word, pos)) fail("JSON 字面量无效")
            pos += word.length
            return value
        }

        private fun readObject(): JsonValue.Obj {
            pos++
            val entries = ArrayList<Pair<String, JsonValue>>()
            skipWhitespace()
            if (peek() == '}') {
                pos++
                return JsonValue.Obj(entries)
            }
            while (true) {
                skipWhitespace()
                if (peek() != '"') fail("JSON 对象键必须是字符串")
                val key = readString()
                skipWhitespace()
                if (peek() != ':') fail("JSON 期望 ':'")
                pos++
                entries.add(key to readValue())
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return JsonValue.Obj(entries)
                    }
                    else -> fail("JSON 对象缺少分隔符")
                }
            }
        }

        private fun readArray(): JsonValue.Arr {
            pos++
            val items = ArrayList<JsonValue>()
            skipWhitespace()
            if (peek() == ']') {
                pos++
                return JsonValue.Arr(items)
            }
            while (true) {
                items.add(readValue())
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return JsonValue.Arr(items)
                    }
                    else -> fail("JSON 数组缺少分隔符")
                }
            }
        }

        private fun readString(): String {
            pos++ // 开头的引号
            val sb = StringBuilder()
            while (pos < text.length) {
                val c = text[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= text.length) fail("JSON 转义不完整")
                        when (val esc = text[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > text.length) fail("JSON Unicode 转义不完整")
                                val code = text.substring(pos, pos + 4).toIntOrNull(16) ?: fail("JSON Unicode 转义无效")
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> fail("JSON 非法转义 \\$esc")
                        }
                    }
                    else -> sb.append(c)
                }
            }
            fail("JSON 字符串未结束")
        }

        private fun readNumber(): JsonValue.Num {
            val start = pos
            if (peek() == '-') pos++
            while (pos < text.length && text[pos] in '0'..'9') pos++
            if (pos < text.length && text[pos] == '.') {
                pos++
                while (pos < text.length && text[pos] in '0'..'9') pos++
            }
            if (pos < text.length && (text[pos] == 'e' || text[pos] == 'E')) {
                pos++
                if (pos < text.length && (text[pos] == '+' || text[pos] == '-')) pos++
                while (pos < text.length && text[pos] in '0'..'9') pos++
            }
            val raw = text.substring(start, pos)
            val value = raw.toDoubleOrNull() ?: fail("JSON 数字无效 '$raw'")
            return JsonValue.Num(value, raw)
        }
    }
}

package com.ptu.campus.shared.parcels

/**
 * 快递100 三个入口的 URL / 表单构造。
 *
 * - 公开查询（与 Android ParcelTracker 一致，无需 key）
 *   1) GET  https://www.kuaidi100.com/autonumber/autoComNum?resultv2=1&text=<单号>
 *      → {"comCode":"zhongtong","num":"...","auto":[{"comCode":"zhongtong","name":"中通快递"}]}
 *   2) GET  https://www.kuaidi100.com/query?type=<com>&postid=<单号>&resultv2=1&temp=<随机>&phone=<手机后四位>
 *      → {"status":"200","nu":"...","com":"zhongtong","state":"3","ischeck":"1",
 *         "data":[{"time":"...","ftime":"...","context":"...","location":"..."}]}
 *
 * - 官方实时查询（需要用户自行申请的 key + customer）
 *   3) POST https://poll.kuaidi100.com/poll/query.do
 *      form: customer=<授权码>&sign=<MD5(param+key+customer).uppercase()>&param=<JSON>
 *      param: {"com":"shunfeng","num":"SF123","phone":"1234","resultv2":"4"}
 */
object Kd100Urls {
    const val PUBLIC_AUTO: String = "https://www.kuaidi100.com/autonumber/autoComNum"
    const val PUBLIC_QUERY: String = "https://www.kuaidi100.com/query"
    const val OFFICIAL_QUERY: String = "https://poll.kuaidi100.com/poll/query.do"

    /** 自动识别快递公司。 */
    fun autoNumUrl(number: String): String = "$PUBLIC_AUTO?resultv2=1&text=${encode(number)}"

    /**
     * 公开轨迹查询。phone 仅在顺丰/京东等需要收件人手机后四位的单号上使用，可传空串。
     * temp 是快递100 用来绕缓存的随机数，传固定值也能用。
     */
    fun queryUrl(com: String, number: String, phone: String = "", temp: String = "0.123456"): String {
        val sb = StringBuilder(PUBLIC_QUERY)
        sb.append("?type=").append(encode(com.trim()))
        sb.append("&postid=").append(encode(number.trim()))
        sb.append("&resultv2=1")
        sb.append("&temp=").append(encode(temp))
        if (phone.trim().isNotEmpty()) sb.append("&phone=").append(encode(phone.trim()))
        return sb.toString()
    }

    /** 官方接口的 param JSON（字段顺序固定，便于测试与排错）。 */
    fun officialParamJson(com: String, number: String, phone: String = ""): String {
        val sb = StringBuilder()
        sb.append("{\"com\":\"").append(jsonEscape(com.trim())).append("\"")
        sb.append(",\"num\":\"").append(jsonEscape(number.trim())).append("\"")
        if (phone.trim().isNotEmpty()) {
            sb.append(",\"phone\":\"").append(jsonEscape(phone.trim())).append("\"")
        }
        sb.append(",\"resultv2\":\"4\"}")
        return sb.toString()
    }

    /** 官方接口签名：MD5(param + key + customer)，结果大写。 */
    fun officialSign(param: String, key: String, customer: String): String =
        Md5.hex(param + key.trim() + customer.trim()).uppercase()

    /** 官方接口的请求体（application/x-www-form-urlencoded）。 */
    fun officialFormBody(customer: String, sign: String, param: String): String =
        "customer=${encode(customer.trim())}&sign=${encode(sign)}&param=${encode(param)}"

    /** JSON 字符串字面量（含首尾引号），给 iOS 侧手动拼官方 param、以及测试用。 */
    fun quote(text: String): String = "\"" + jsonEscape(text) + "\""

    private const val HEX = "0123456789ABCDEF"

    /** RFC 3986 百分号编码（保留 A-Z a-z 0-9 - _ . ~）。 */
    fun encode(text: String): String {
        val bytes = text.encodeToByteArray()
        val sb = StringBuilder(bytes.size)
        for (byte in bytes) {
            val value = byte.toInt() and 0xFF
            val ch = value.toChar()
            val unreserved = ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' ||
                ch == '-' || ch == '_' || ch == '.' || ch == '~'
            if (unreserved) {
                sb.append(ch)
            } else {
                sb.append('%').append(HEX[value ushr 4]).append(HEX[value and 0x0F])
            }
        }
        return sb.toString()
    }

    private fun jsonEscape(text: String): String {
        val sb = StringBuilder(text.length + 8)
        for (ch in text) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch < ' ') {
                    val code = ch.code
                    sb.append("\\u00")
                    sb.append(HEX[(code ushr 4) and 0x0F])
                    sb.append(HEX[code and 0x0F])
                } else {
                    sb.append(ch)
                }
            }
        }
        return sb.toString()
    }
}

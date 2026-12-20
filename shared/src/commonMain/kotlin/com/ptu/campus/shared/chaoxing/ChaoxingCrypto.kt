package com.ptu.campus.shared.chaoxing

import com.ptu.campus.shared.wanxiao.Aes128
import com.ptu.campus.shared.wanxiao.WanxiaoCrypto

/**
 * 超星 passport2 登录表单的 AES：AES-128-CBC / PKCS7，key 与 iv 同为固定 16 字节 ASCII。
 *
 * 常量来自 passport2 登录页 login.js（2026-12 实测有效），与 Android `CxAes` 完全一致。
 * 只做加密，不做解密：iOS / Android 都只需要把账号密码送上去。
 */
object ChaoxingCrypto {

    /** login.js 里的固定 key，同时也是 iv。 */
    const val LOGIN_KEY: String = "u2oh6Vu^HWe4_AES"

    /** 用默认 key 加密账号或密码（返回 Base64）。 */
    fun encryptLoginField(plain: String): String? = aesCbcEncrypt(plain, LOGIN_KEY, LOGIN_KEY)

    /**
     * AES-128-CBC + PKCS7，输出标准 Base64。
     * key / iv 不是 16 字节时返回 null（调用方按「加密失败」处理）。
     */
    fun aesCbcEncrypt(plain: String, keyText: String, ivText: String): String? {
        val key = keyText.encodeToByteArray()
        val iv = ivText.encodeToByteArray()
        if (key.size != 16 || iv.size != 16) return null
        val padded = pkcs7Pad(plain.encodeToByteArray(), 16)
        val out = ByteArray(padded.size)
        var previous = iv
        var offset = 0
        while (offset < padded.size) {
            val block = ByteArray(16)
            for (i in 0 until 16) {
                block[i] = (padded[offset + i].toInt() xor previous[i].toInt()).toByte()
            }
            previous = Aes128.ecbEncrypt(block, key)
            previous.copyInto(out, offset)
            offset += 16
        }
        return WanxiaoCrypto.base64Encode(out)
    }

    /** PKCS#7 填充：末块补 n 个值为 n 的字节。 */
    internal fun pkcs7Pad(input: ByteArray, blockSize: Int): ByteArray {
        val padCount = blockSize - (input.size % blockSize)
        val out = ByteArray(input.size + padCount)
        input.copyInto(out)
        for (i in input.size until out.size) out[i] = padCount.toByte()
        return out
    }
}

/** 学习通各业务域名与路径，集中在一处便于对照 Android `ChaoxingClient`。 */
object ChaoxingEndpoints {
    const val PASSPORT: String = "https://passport2.chaoxing.com"
    const val MOOC_API: String = "https://mooc1-api.chaoxing.com"
    const val MOOC_ANS: String = "https://mooc2-ans.chaoxing.com"

    /** 与 Android 完全一致的移动端 UA；超星会按 UA 返回不同的手机页。 */
    const val UA: String =
        "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/124.0.0.0 Mobile Safari/537.36"

    /** 登录页：先取一次以建立 JSESSIONID，服务端会按会话校验表单来源。 */
    fun loginPage(fid: String): String = "$PASSPORT/login?fid=$fid&refer=https%3A%2F%2Fi.chaoxing.com"

    fun fanyalogin(): String = "$PASSPORT/fanyalogin"

    /** 把 passport2 会话同步到业务域；部分账号返回「无访问权限」，不阻断登录。 */
    fun cookies(fid: String): String = "$PASSPORT/api/cookies?fid=$fid"

    /** 受保护页面：用来判断会话是否真的有效（未登录会跳 passport2）。 */
    fun sessionProbe(): String = "$MOOC_API/mycourse/studentcourse"

    fun courseList(): String = "$MOOC_ANS/mooc2-ans/visit/courses/list"

    fun courseListFallback(): String = "$MOOC_API/mycourse/studentcourse"

    fun workList(courseId: String, classId: String): String =
        "$MOOC_API/phone/moocAnalysis/workList?courseId=$courseId&classId=$classId"

    fun examList(courseId: String, classId: String): String =
        "$MOOC_API/phone/moocAnalysis/examList?courseId=$courseId&classId=$classId"

    /** 作业详情页（task-work）地址，`detailPath` 可能是相对路径或完整 URL。 */
    fun detailUrl(detailPath: String): String =
        if (detailPath.startsWith("http")) detailPath else "$MOOC_API/${detailPath.trimStart('/')}"
}

package com.ptu.campus.cpdaily

import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 今日校园 first_v4 提交协议用到的三段密码学原语。
 *
 * bodyString      AES-128-CBC / PKCS7，key=hru89rwr87Nthifa，16 字节固定 IV
 * Cpdaily-Extension  DES-CBC / PKCS5，key=b3L26XNL，IV=0102030405060708
 * CpdailyInfo        DES-CBC / PKCS5，key=ST83=@XV，同一 IV
 * IAP 密码加密       AES-128-CBC / PKCS7，key=salt[:16]，同一 IV
 *
 * 全部走 Android 自带的 JCE（AES/DES 均在 android.jar 内），不引入第三方密码库。
 * 向量见 CpdailyCryptoTest：用 Python pycryptodome + pyDes 独立算出，逐字节对齐。
 */
object CpdailyCrypto {
    val ATT_AES_KEY: ByteArray = "hru89rwr87Nthifa".toByteArray(Charsets.UTF_8)
    val ATT_AES_IV: ByteArray = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 1, 2, 3, 4, 5, 6, 7)
    const val ATT_DES_KEY = "b3L26XNL"
    const val CPD_INFO_DES_KEY = "ST83=@XV"
    private val DES_IV: ByteArray = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)

    private fun b64(bytes: ByteArray): String =
        Base64.getEncoder().encodeToString(bytes)

    /** 签到表单 bodyString。 */
    fun encryptBodyString(json: String): String = aesCbcBase64(json, ATT_AES_KEY, ATT_AES_IV)

    /** 请求头 Cpdaily-Extension。 */
    fun encryptDeviceInfo(json: String): String = desCbcBase64(json, ATT_DES_KEY)

    /** 请求头 CpdailyInfo。 */
    fun encryptCpdailyInfo(json: String): String = desCbcBase64(json, CPD_INFO_DES_KEY)

    /** 统一身份认证新版密码：AES-CBC(salt[:16]) over random64 + password。 */
    fun encryptIapPassword(randomPrefix: String, password: String, salt: String): String {
        val key = salt.toByteArray(Charsets.UTF_8).copyOf(16)
        return aesCbcBase64(randomPrefix + password, key, ATT_AES_IV)
    }

    fun aesCbcBase64(text: String, key: ByteArray, iv: ByteArray): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return b64(cipher.doFinal(text.toByteArray(Charsets.UTF_8)))
    }

    fun desCbcBase64(text: String, key: String): String {
        val cipher = Cipher.getInstance("DES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key.toByteArray(Charsets.UTF_8), "DES"),
            IvParameterSpec(DES_IV),
        )
        return b64(cipher.doFinal(text.toByteArray(Charsets.UTF_8)))
    }

    /** 和 cpl_login._rand 同一字符表；用于 IAP AES 加密的前缀。 */
    fun randomIapPrefix(length: Int = 64): String {
        val base = "ABCDEFGHJKMNPQRSTWXYZabcdefhijkmnprstwxyz2345678"
        val rnd = java.security.SecureRandom()
        return buildString(length) { repeat(length) { append(base[rnd.nextInt(base.length)]) } }
    }
}

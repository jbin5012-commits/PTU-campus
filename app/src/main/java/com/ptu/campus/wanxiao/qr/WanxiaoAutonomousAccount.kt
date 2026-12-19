package com.ptu.campus.wanxiao.qr

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

/**
 * 独立登录得到的持久档案。只保存续期所需字段，不保存用户令牌、原始登录响应或密钥材料。
 * session 以及设备/账号标识由 AndroidKeyStore AES-GCM 封存到 noBackupFilesDir。
 */
data class WanxiaoAutonomousAccount(
    val session: String,
    val asn: String,
    val customerId: String,
    val phone: String,
    val loginDeviceId: String,
    val tsmImei: String,
    val customerCode: String,
    val appVersion: Int,
    val mobileModel: String,
    val osName: String,
    val iccid: String,
    /** 校园卡账户号（登录资料中的 ecardOutid / 绑卡 outid）；水电与一卡通都用它定位本人账户。 */
    val outId: String = "",
) {
    fun toProfile(): WanxiaoTsmProfile = WanxiaoTsmProfile(
        sessionId = session, asn = asn, customerId = customerId, imei = tsmImei, msisdn = phone,
        customerCode = customerCode, appVersion = appVersion, mobileModel = mobileModel,
        osName = osName, partner = 1, iccid = iccid,
    )

    fun maskedPhone(): String = if (phone.length >= 7) phone.take(3) + "****" + phone.takeLast(4) else "已登录"

    companion object {
        /** 从完整登录响应的 user 提取 TSM 档案。映射错误时返回 null，绝不落盘。 */
        fun fromLogin(phone: String, loginDeviceId: String, result: WanxiaoLoginResult): WanxiaoAutonomousAccount? {
            return try {
                val user = result.user
                val binds = user.optJSONArray("bindEcardInfo")
                val first = if (binds != null && binds.length() > 0) binds.optJSONObject(0) else null
                val param = first?.opt("param")?.let { raw ->
                    when (raw) {
                        is JSONObject -> raw
                        is String -> JSONObject(raw)
                        else -> null
                    }
                } ?: return null
                val asn = param.optString("asn", "").trim().ifEmpty { user.optString("asn", "").trim() }
                val customer = param.optString("customerid", "").trim()
                    .ifEmpty { user.optString("ecardCustomerid", "").trim() }
                    .ifEmpty { user.optString("customerid", "").trim() }
                if (!Digits.matches(asn) || asn.length > 19 || !Digits.matches(customer) || customer.length > 19) return null
                // 校验 64 位无符号上界；TSM 信封以十进制字符串发送。
                if (asn.toBigIntegerOrNull() == null || asn.toBigInteger() >= BigInteger64) return null
                val customerCode = user.optString("customId", "").trim().ifEmpty { "1355" }
                val appVersion = user.optString("wanxiaoVersion", "").trim().toIntOrNull()?.takeIf { it > 0 } ?: 1050836101
                val model = user.optString("telephoneModel", "").trim().take(80).ifEmpty { "Redmi K20 Pro Premium Edition" }
                val rawOs = user.optString("systemType", "").trim().lowercase()
                val osName = if (rawOs.startsWith("android")) rawOs else "android 13"
                val tsmImei = UUID.randomUUID().toString()
                // 同一账号的绑卡 param.outid 与顶层 ecardOutid 一致；旧账号可能只有 authStuNo（学号）。
                val outId = listOf(
                    param.optString("outid", ""),
                    user.optString("ecardOutid", ""),
                    user.optString("authStuNo", ""),
                ).map { it.trim() }.firstOrNull { it.length in 1..32 && Digits.matches(it) }.orEmpty()
                WanxiaoAutonomousAccount(
                    session = result.session, asn = asn, customerId = customer, phone = phone,
                    loginDeviceId = loginDeviceId, tsmImei = tsmImei, customerCode = customerCode,
                    appVersion = appVersion, mobileModel = model, osName = osName,
                    iccid = user.optString("iccid", "").trim().take(32),
                    outId = outId,
                ).also { it.toProfile().validate() }
            } catch (_: Exception) {
                null
            }
        }

        private val BigInteger64 = java.math.BigInteger("18446744073709551616")
    }
}

private val Digits = Regex("\\d+")

/** AndroidKeyStore 加密的自主账号保险库；没有可恢复的明文副本。 */
class WanxiaoAccountVault(private val context: Context) {
    private val file: File get() = File(context.noBackupFilesDir, "wanxiao_autonomous_account.bin")

    @Synchronized
    fun save(account: WanxiaoAutonomousAccount): Boolean {
        return try {
            val obj = JSONObject().apply {
                put("v", 2); put("session", account.session); put("asn", account.asn)
                put("customerId", account.customerId); put("phone", account.phone)
                put("loginDeviceId", account.loginDeviceId); put("tsmImei", account.tsmImei)
                put("customerCode", account.customerCode); put("appVersion", account.appVersion)
                put("mobileModel", account.mobileModel); put("osName", account.osName); put("iccid", account.iccid)
                put("outId", account.outId)
            }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val sealed = cipher.iv + cipher.doFinal(obj.toString().toByteArray(Charsets.UTF_8))
            val tmp = File(context.noBackupFilesDir, "wanxiao_autonomous_account.tmp")
            tmp.writeBytes(sealed)
            if (!tmp.renameTo(file)) { tmp.delete(); return false }
            true
        } catch (_: Throwable) {
            false
        }
    }

    @Synchronized
    fun load(): WanxiaoAutonomousAccount? {
        return try {
            if (!file.isFile || file.length() !in 30..32768) return null
            val sealed = file.readBytes()
            val plain = try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, existingKey(), GCMParameterSpec(128, sealed.copyOfRange(0, 12)))
                cipher.doFinal(sealed.copyOfRange(12, sealed.size))
            } finally { sealed.fill(0) }
            val obj = JSONObject(String(plain, Charsets.UTF_8)).also { plain.fill(0) }
            // v1 档案没有 outId，仍可用于动态码；重新登录或手动填写账户号后即可同步水电。
            val version = obj.optInt("v")
            if (version != 1 && version != 2) return null
            WanxiaoAutonomousAccount(
                session = obj.getString("session"), asn = obj.getString("asn"),
                customerId = obj.getString("customerId"), phone = obj.getString("phone"),
                loginDeviceId = obj.getString("loginDeviceId"), tsmImei = obj.getString("tsmImei"),
                customerCode = obj.getString("customerCode"), appVersion = obj.getInt("appVersion"),
                mobileModel = obj.getString("mobileModel"), osName = obj.getString("osName"), iccid = obj.optString("iccid", ""),
                outId = obj.optString("outId", "").trim().takeIf { version >= 2 && Digits.matches(it) && it.length <= 32 }.orEmpty(),
            ).takeIf { runCatching { it.toProfile().validate() }.isSuccess }
        } catch (_: Throwable) {
            null
        }
    }

    @Synchronized
    fun clear() {
        runCatching { file.delete() }
        runCatching { File(context.noBackupFilesDir, "wanxiao_autonomous_account.tmp").delete() }
        runCatching {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (ks.containsAlias(KEY_ALIAS)) ks.deleteEntry(KEY_ALIAS)
        }
    }

    private fun existingKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
            ?: throw IllegalStateException("vault key missing")
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build(),
        )
        return gen.generateKey()
    }

    companion object { private const val KEY_ALIAS = "ptu_wanxiao_independent_session_v1" }
}

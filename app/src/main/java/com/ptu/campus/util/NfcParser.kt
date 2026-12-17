package com.ptu.campus.util

import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.MifareClassic
import android.nfc.tech.MifareUltralight
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.nfc.tech.NfcA
import android.nfc.tech.NfcB
import android.nfc.tech.NfcF
import android.nfc.tech.NfcV
import java.nio.charset.Charset

/**
 * NFC 标签读取与解析（纯函数部分放这里，便于 JVM 单测；与 Android 框架打交道的调用都在 NfcReader 对象里）。
 *
 * 校园卡 / 手环 / 手机 NFC 模拟的「校园身份码」通常以 NDEF 文本记录或 URI 记录写入：
 *  - 文本记录： TNF_WELL_KNOWN + RTD_TEXT（语言码 2 字节 + UTF-8 文本）
 *  - URI 记录： TNF_WELL_KNOWN + RTD_URI（前缀缩写字节 + 余下 URI）
 *  - MIME 记录：TNF_MIME_MEDIA（text/plain 等）
 *  - 外部类型 / 未知类型：TNF_EXTERNAL_TYPE / TNF_UNKNOWN，直接取 payload 尝试按 UTF-8 解码
 * 本类按上述顺序把能读到的第一段文本当作码值候选，全部候选按顺序返回，界面可选择写入身份码的那一条。
 */
object NfcParser {

    /** 从 NDEF 消息里提取所有文本候选（保持记录顺序，去重、去空白）。 */
    fun candidatesFromNdef(msg: NdefMessage?): List<String> {
        if (msg == null) return emptyList()
        val out = ArrayList<String>()
        for (r in msg.records) {
            val s = textOf(r)?.trim().orEmpty()
            if (s.isNotEmpty() && s !in out) out.add(s)
        }
        return out
    }

    /** 单条 NDEF 记录 → 可读文本；无法识别返回 null。 */
    fun textOf(r: NdefRecord?): String? {
        if (r == null) return null
        return try {
            when (r.tnf) {
                NdefRecord.TNF_WELL_KNOWN -> {
                    when {
                        r.type.contentEquals(NdefRecord.RTD_TEXT) -> decodeTextPayload(r.payload)
                        r.type.contentEquals(NdefRecord.RTD_URI) -> decodeUriPayload(r.payload)
                        r.type.contentEquals(NdefRecord.RTD_SMART_POSTER) -> {
                            val nested = NdefMessage(r.payload)
                            candidatesFromNdef(nested).firstOrNull()
                        }
                        else -> r.payload.toString(Charsets.UTF_8).trim().takeIf { it.isNotEmpty() }
                    }
                }
                NdefRecord.TNF_MIME_MEDIA -> {
                    val mime = String(r.type, Charsets.US_ASCII).lowercase()
                    when {
                        mime.startsWith("text/") -> r.payload.toString(Charsets.UTF_8).trim()
                        mime == "application/vnd.wfa.wsc" -> null // Wi-Fi 配网记录，不是码值
                        else -> null
                    }
                }
                NdefRecord.TNF_ABSOLUTE_URI -> String(r.type, Charsets.UTF_8)
                NdefRecord.TNF_EXTERNAL_TYPE, NdefRecord.TNF_UNKNOWN, NdefRecord.TNF_EMPTY -> {
                    val s = r.payload.toString(Charsets.UTF_8).trim()
                    if (s.isEmpty() || s.any { it.code < 0x20 && it != '\n' && it != '\t' }) null else s
                }
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
    }

    /** RTD_TEXT：首字节状态位 bit7=0 为 UTF-8（本实现只认 UTF-8，其它按 Latin-1 兜底），低 6 位 = 语言码长度。 */
    fun decodeTextPayload(payload: ByteArray): String? {
        if (payload.isEmpty()) return null
        val status = payload[0].toInt() and 0xFF
        val langLen = status and 0x3F
        val start = 1 + langLen
        if (start > payload.size) return null
        val enc = if (status and 0x80 == 0) Charsets.UTF_8 else Charset.forName("ISO-8859-1")
        return String(payload, start, payload.size - start, enc).trim().takeIf { it.isNotEmpty() }
    }

    /** RTD_URI：首字节是 URI 前缀缩写码，查表补全。 */
    fun decodeUriPayload(payload: ByteArray): String? {
        if (payload.isEmpty()) return null
        val code = payload[0].toInt() and 0xFF
        val prefix = URI_PREFIXES.getOrElse(code) { "" }
        val rest = String(payload, 1, payload.size - 1, Charsets.UTF_8)
        return (prefix + rest).trim().takeIf { it.isNotEmpty() }
    }

    /** 标签支持的技术列表（短名），给界面展示与码源记录。 */
    fun techList(tag: Tag?): List<String> {
        val t = tag?.techList ?: return emptyList()
        return t.map { it.substringAfterLast('.') }
    }

    /** UID 转大写十六进制（无分隔）。 */
    fun uidHex(tag: Tag?): String {
        val id = tag?.id ?: return ""
        return id.joinToString("") { "%02X".format(it) }
    }

    /** 标签类型描述，如 "MIFARE Classic 1K" / "NDEF" / "NfcA"。 */
    fun describeType(tag: Tag?): String {
        if (tag == null) return ""
        val techs = techList(tag)
        return when {
            techs.any { it == "MifareClassic" } -> {
                val m = MifareClassic.get(tag)
                when (m?.type) {
                    MifareClassic.TYPE_CLASSIC -> if (m.size == 1024) "MIFARE Classic 1K" else "MIFARE Classic 4K"
                    MifareClassic.TYPE_PLUS -> "MIFARE Plus"
                    MifareClassic.TYPE_PRO -> "MIFARE Pro"
                    else -> "MIFARE Classic"
                }
            }
            techs.any { it == "MifareUltralight" } -> {
                val u = MifareUltralight.get(tag)
                if (u?.type == MifareUltralight.TYPE_ULTRALIGHT_C) "MIFARE Ultralight C" else "MIFARE Ultralight"
            }
            techs.any { it == "Ndef" } -> "NDEF 标签"
            techs.any { it == "NdefFormatable" } -> "NDEF 可格式化标签"
            techs.any { it == "IsoDep" } -> "ISO-DEP (ISO 14443-4)"
            techs.any { it == "NfcA" } -> "NfcA (ISO 14443-3A)"
            techs.any { it == "NfcB" } -> "NfcB (ISO 14443-3B)"
            techs.any { it == "NfcF" } -> "NfcF (FeliCa)"
            techs.any { it == "NfcV" } -> "NfcV (ISO 15693)"
            else -> techs.firstOrNull() ?: "未知标签"
        }
    }

    /** 读取一个 Tag 的 NDEF 记录（只在支持 Ndef 时有效）；非 NDEF 标签返回空列表。 */
    fun readNdef(tag: Tag?): List<String> {
        if (tag == null) return emptyList()
        val ndef = Ndef.get(tag) ?: return emptyList()
        return try {
            candidatesFromNdef(ndef.ndefMessage)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /** 标签是否有 NDEF 且可写（仅用于展示，不主动写卡）。 */
    fun isWritable(tag: Tag?): Boolean = runCatching { Ndef.get(tag)?.isWritable == true }.getOrDefault(false)

    /** 读取时是否处于「只读 / 密码保护」状态（MifareClassic 是否有未认证扇区仅作提示用，不做破解）。 */
    fun ndefType(tag: Tag?): String = runCatching { Ndef.get(tag)?.type.orEmpty() }.getOrDefault("")

    /** 给界面的一句话摘要。 */
    fun summary(tag: Tag?): String {
        if (tag == null) return ""
        val techs = techList(tag)
        val uid = uidHex(tag)
        return buildString {
            append(describeType(tag))
            if (uid.isNotEmpty()) append(" · UID ").append(uid)
            if (techs.isNotEmpty()) append(" · ").append(techs.joinToString("/"))
        }
    }

    /** 常见技术名集合（判断某标签是否属于「只读 UID 卡」：没有 NDEF 也没有可写区）。 */
    fun isReadOnlyUidOnly(tag: Tag?): Boolean {
        if (tag == null) return false
        val techs = techList(tag)
        return "Ndef" !in techs && (techs.any { it == "NfcA" || it == "NfcB" || it == "NfcV" || it == "NfcF" })
    }

    /** ISO-DEP ATR 十六进制（部分卡片用它区分 CPU 卡 / DESFire）。 */
    fun atrHex(tag: Tag?): String {
        val iso = IsoDep.get(tag) ?: return ""
        return iso.hiLayerResponse?.joinToString("") { "%02X".format(it) }.orEmpty()
    }

    private val URI_PREFIXES = listOf(
        "", "http://www.", "https://www.", "http://", "https://", "tel:", "mailto:",
        "ftp://anonymous:anonymous@", "ftp://ftp.", "ftps://", "sftp://", "smb://", "nfs://",
        "ftp://", "dav://", "news:", "telnet://", "imap:", "rtsp://", "urn:", "pop:",
        "sip:", "sips:", "tftp:", "btspp://", "btl2cap://", "btgoep://", "tcpobex://",
        "irdaobex://", "file://", "urn:epc:id:", "urn:epc:tag:", "urn:epc:pat:",
        "urn:epc:raw:", "urn:epc:", "urn:nfc:",
    )
}

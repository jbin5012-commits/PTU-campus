package com.ptu.campus.shared.parcels

import java.security.MessageDigest

/**
 * MD5 hex helper used by the 快递100 signature (MD5(param + key + customer)).
 *
 * The hand-written ARX implementation that used to live here could loop forever
 * inside the Android unit-test JVM (the compiled round loop never advanced its
 * counter), which hung the whole `:shared:testDebugUnitTest` executor, so the
 * platform digest is used instead: it is the same algorithm, is verifiable
 * against the RFC 1321 vectors in ParcelLogicTest, and cannot spin.
 */
internal object Md5 {

    fun hex(text: String): String = hex(text.encodeToByteArray())

    fun hex(data: ByteArray): String {
        val digest = MessageDigest.getInstance("MD5").digest(data)
        val out = StringBuilder(digest.size * 2)
        for (byte in digest) {
            val value = byte.toInt() and 0xFF
            out.append(HEX[value ushr 4])
            out.append(HEX[value and 0x0F])
        }
        return out.toString()
    }

    private const val HEX = "0123456789abcdef"
}

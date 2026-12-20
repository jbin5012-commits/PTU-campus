package com.ptu.campus.shared.sm

/**
 * SM2 的随机标量来源。commonMain 里没有密码学安全随机数，所以按平台各给一份：
 * Android 用 `java.security.SecureRandom`，iOS 用 `SecRandomCopyBytes`。
 */
internal expect object SecureRandomBytes {
    fun next(count: Int): ByteArray
}

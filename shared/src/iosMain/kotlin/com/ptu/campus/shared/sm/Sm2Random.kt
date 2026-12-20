package com.ptu.campus.shared.sm

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Security.SecRandomCopyBytes
import platform.Security.kSecRandomDefault
import platform.Security.kSecSuccess

@OptIn(ExperimentalForeignApi::class)
internal actual object SecureRandomBytes {
    actual fun next(count: Int): ByteArray {
        val out = ByteArray(count)
        out.usePinned { pinned ->
            val status = SecRandomCopyBytes(kSecRandomDefault, count.toULong(), pinned.addressOf(0))
            check(status == kSecSuccess) { "SecRandomCopyBytes 失败：$status" }
        }
        return out
    }
}

package com.ptu.campus.shared.sm

import java.security.SecureRandom

internal actual object SecureRandomBytes {
    private val random = SecureRandom()

    actual fun next(count: Int): ByteArray {
        val out = ByteArray(count)
        random.nextBytes(out)
        return out
    }
}

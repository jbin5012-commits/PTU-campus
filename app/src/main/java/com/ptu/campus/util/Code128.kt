package com.ptu.campus.util

import com.ptu.campus.shared.Barcode128

/** Minimal Code128-B encoder. Returns modules (true = black bar). */
object Code128 {
    fun encode(text: String): BooleanArray =
        Barcode128.encodeBits(text).map { it == '1' }.toBooleanArray()
}

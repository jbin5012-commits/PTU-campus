package com.ptu.campus.shared.sm

/**
 * SM3 杂凑（GB/T 32905-2016）的纯 Kotlin 实现。
 *
 * 共享模块不能引第三方依赖，iOS 也没有系统 SM3，所以这里自己写压缩函数。
 * 只实现单块流式拼接的 `digest`，够 SM2 的 C3 与 KDF 使用。
 */
internal object Sm3 {

    private val IV = intArrayOf(
        0x7380166f, 0x4914b2b9, 0x172442d7, 0xda8a0600.toInt(),
        0xa96f30bc.toInt(), 0x163138aa, 0xe38dee4d.toInt(), 0xb0fb0e4e.toInt(),
    )

    fun digest(input: ByteArray): ByteArray {
        val bitLength = input.size.toLong() * 8
        // 0x80 + 补零 + 8 字节长度；补零后长度是 64 的整数倍。
        val padLength = (56 - (input.size + 1) % 64 + 64) % 64
        val total = input.size + 1 + padLength + 8
        val msg = ByteArray(total)
        input.copyInto(msg, 0)
        msg[input.size] = 0x80.toByte()
        for (i in 0 until 8) {
            msg[total - 1 - i] = ((bitLength ushr (8 * i)) and 0xFF).toByte()
        }

        val v = IV.copyOf()
        val w = IntArray(68)
        val w1 = IntArray(64)
        var offset = 0
        while (offset < total) {
            for (j in 0 until 16) {
                val p = offset + j * 4
                w[j] = ((msg[p].toInt() and 0xFF) shl 24) or
                    ((msg[p + 1].toInt() and 0xFF) shl 16) or
                    ((msg[p + 2].toInt() and 0xFF) shl 8) or
                    (msg[p + 3].toInt() and 0xFF)
            }
            for (j in 16 until 68) {
                val x = w[j - 16] xor w[j - 9] xor rotl(w[j - 3], 15)
                w[j] = p1(x) xor rotl(w[j - 13], 7) xor w[j - 6]
            }
            for (j in 0 until 64) {
                w1[j] = w[j] xor w[j + 4]
            }

            var a = v[0]
            var b = v[1]
            var c = v[2]
            var d = v[3]
            var e = v[4]
            var f = v[5]
            var g = v[6]
            var h = v[7]

            for (j in 0 until 64) {
                val t = if (j < 16) 0x79cc4519 else 0x7a879d8a
                val a12 = rotl(a, 12)
                val ss1 = rotl(a12 + e + rotl(t, j and 31), 7)
                val ss2 = ss1 xor a12
                val tt1 = ff(j, a, b, c) + d + ss2 + w1[j]
                val tt2 = gg(j, e, f, g) + h + ss1 + w[j]
                d = c
                c = rotl(b, 9)
                b = a
                a = tt1
                h = g
                g = rotl(f, 19)
                f = e
                e = p0(tt2)
            }

            v[0] = v[0] xor a
            v[1] = v[1] xor b
            v[2] = v[2] xor c
            v[3] = v[3] xor d
            v[4] = v[4] xor e
            v[5] = v[5] xor f
            v[6] = v[6] xor g
            v[7] = v[7] xor h
            offset += 64
        }

        val out = ByteArray(32)
        for (i in 0 until 8) {
            out[i * 4] = (v[i] ushr 24).toByte()
            out[i * 4 + 1] = (v[i] ushr 16).toByte()
            out[i * 4 + 2] = (v[i] ushr 8).toByte()
            out[i * 4 + 3] = v[i].toByte()
        }
        return out
    }

    /** SM3(KDF) 计数器模式的单步：SM3(z || counter[4] 大端)。 */
    fun kdfStep(z: ByteArray, counter: Int): ByteArray {
        val block = ByteArray(z.size + 4)
        z.copyInto(block, 0)
        block[z.size] = (counter ushr 24).toByte()
        block[z.size + 1] = (counter ushr 16).toByte()
        block[z.size + 2] = (counter ushr 8).toByte()
        block[z.size + 3] = counter.toByte()
        return digest(block)
    }

    private fun rotl(x: Int, n: Int): Int {
        val s = n and 31
        if (s == 0) return x
        return (x shl s) or (x ushr (32 - s))
    }

    private fun p0(x: Int): Int = x xor rotl(x, 9) xor rotl(x, 17)

    private fun p1(x: Int): Int = x xor rotl(x, 15) xor rotl(x, 23)

    private fun ff(j: Int, x: Int, y: Int, z: Int): Int =
        if (j < 16) x xor y xor z else (x and y) or (x and z) or (y and z)

    private fun gg(j: Int, x: Int, y: Int, z: Int): Int =
        if (j < 16) x xor y xor z else (x and y) or (x.inv() and z)
}

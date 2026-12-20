package com.ptu.campus.shared.parcels

/**
 * MD5 hex helper used by the 快递100 signature (MD5(param + key + customer)).
 *
 * 纯 Kotlin 实现。common 代码里不能出现 `java.security.MessageDigest`，那会让
 * Kotlin/Native 的 iOS 目标编译失败（CI 的 KMP job 就是这么挂的）。算法按
 * RFC 1321 展开，常量与移位表写死，Android / iOS 结果一致；`Md5Test` 用
 * RFC 1321 官方向量校验。
 *
 * 循环是定长的，任何输入都不会阻塞（旧的手写 ARX 版本会在 JVM 里死循环）。
 */
internal object Md5 {

    fun hex(text: String): String = hex(text.encodeToByteArray())

    fun hex(data: ByteArray): String {
        val digest = digest(data)
        val out = StringBuilder(digest.size * 2)
        for (byte in digest) {
            val value = byte.toInt() and 0xFF
            out.append(HEX[value ushr 4])
            out.append(HEX[value and 0x0F])
        }
        return out.toString()
    }

    private fun digest(input: ByteArray): ByteArray {
        val bitLength = input.size.toLong() * 8L
        val remainder = input.size % 64
        val padLength = if (remainder < 56) 56 - remainder else 120 - remainder
        val buffer = ByteArray(input.size + padLength + 8)
        input.copyInto(buffer)

        buffer[input.size] = 0x80.toByte()
        for (index in 0 until 8) {
            buffer[buffer.size - 8 + index] = ((bitLength ushr (8 * index)) and 0xFF).toByte()
        }

        var a0 = 0x67452301
        var b0 = -0x10325477 // 0xEFCDAB89
        var c0 = -0x67452302 // 0x98BADCFE
        var d0 = 0x10325476

        val words = IntArray(16)
        var offset = 0
        while (offset < buffer.size) {
            for (index in 0 until 16) {
                val base = offset + index * 4
                words[index] = (buffer[base].toInt() and 0xFF) or
                    ((buffer[base + 1].toInt() and 0xFF) shl 8) or
                    ((buffer[base + 2].toInt() and 0xFF) shl 16) or
                    ((buffer[base + 3].toInt() and 0xFF) shl 24)
            }

            var a = a0
            var b = b0
            var c = c0
            var d = d0

            for (index in 0 until 64) {
                val block: Int
                val slot: Int
                when (index) {
                    in 0..15 -> {
                        block = (b and c) or (b.inv() and d)
                        slot = index
                    }
                    in 16..31 -> {
                        block = (d and b) or (d.inv() and c)
                        slot = (5 * index + 1) % 16
                    }
                    in 32..47 -> {
                        block = b xor c xor d
                        slot = (3 * index + 5) % 16
                    }
                    else -> {
                        block = c xor (b or d.inv())
                        slot = (7 * index) % 16
                    }
                }
                val mixed = a + block + K[index] + words[slot]
                a = d
                d = c
                c = b
                b += rotateLeft(mixed, S[index])
            }

            a0 += a
            b0 += b
            c0 += c
            d0 += d
            offset += 64
        }

        val result = ByteArray(16)
        writeLittleEndian(result, 0, a0)
        writeLittleEndian(result, 4, b0)
        writeLittleEndian(result, 8, c0)
        writeLittleEndian(result, 12, d0)
        return result
    }

    private fun writeLittleEndian(target: ByteArray, offset: Int, value: Int) {
        for (index in 0 until 4) {
            target[offset + index] = ((value ushr (8 * index)) and 0xFF).toByte()
        }
    }

    private fun rotateLeft(value: Int, bits: Int): Int = (value shl bits) or (value ushr (32 - bits))

    private const val HEX = "0123456789abcdef"

    /** RFC 1321 的 64 步常量：K[i] = floor(2^32 * abs(sin(i + 1)))。 */
    private val K = intArrayOf(
        -680876936, -389564586, 606105819, -1044525330,
        -176418897, 1200080426, -1473231341, -45705983,
        1770035416, -1958414417, -42063, -1990404162,
        1804603682, -40341101, -1502002290, 1236535329,
        -165796510, -1069501632, 643717713, -373897302,
        -701558691, 38016083, -660478335, -405537848,
        568446438, -1019803690, -187363961, 1163531501,
        -1444681467, -51403784, 1735328473, -1926607734,
        -378558, -2022574463, 1839030562, -35309556,
        -1530992060, 1272893353, -155497632, -1094730640,
        681279174, -358537222, -722521979, 76029189,
        -640364487, -421815835, 530742520, -995338651,
        -198630844, 1126891415, -1416354905, -57434055,
        1700485571, -1894986606, -1051523, -2054922799,
        1873313359, -30611744, -1560198380, 1309151649,
        -145523070, -1120210379, 718787259, -343485551
    )

    private val S = intArrayOf(
        7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22,
        5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20,
        4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23,
        6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21
    )
}

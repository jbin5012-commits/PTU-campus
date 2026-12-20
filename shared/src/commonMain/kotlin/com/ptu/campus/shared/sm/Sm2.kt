package com.ptu.campus.shared.sm

/**
 * SM2 公钥加密（GB/T 32918.4-2016）的纯 Kotlin 实现，输出 C1C3C2 十六进制。
 *
 * 为什么在共享层实现：iOS 没有系统 SM2，Swift 侧也不允许引第三方包；而 Android
 * 用的是 BouncyCastle 的 `SM2Engine`。把这块放进 `commonMain` 后，两端走同一份
 * 代码，并且能在 JVM 单测里用 BouncyCastle 反向解密验证（见 `Sm2BcTest`）。
 *
 * 只实现「公钥加密」这一条链路（教务登录的账号/密码），不做签名、密钥交换与解密。
 * 曲线参数固定为 sm2p256v1；实现用 Jacobian 坐标避免逐点求逆，标量乘法不是常数
 * 时间的——这里加密的是登录请求里的账号密码，属于客户端本地计算，没有可观测的
 * 远端计时侧信道，故不做盲化。
 */
object Sm2 {

    /**
     * 用未压缩公钥（`04 || X || Y`，也接受不带 `04` 的 `X || Y`）加密 UTF-8 明文，
     * 返回小写十六进制 `C1 || C3 || C2`，与 Android 端 `SM2Engine(Mode.C1C3C2)` 一致。
     *
     * 公钥非法、明文为空或随机源失败时返回 `null`，不抛异常，方便 Swift 侧判空。
     */
    fun encrypt(plain: String, publicKeyHex: String): String? {
        if (plain.isEmpty()) return null
        return try {
            val key = Sm2Curve.parsePublicKey(publicKeyHex)
            val message = plain.encodeToByteArray()
            encryptBytes(message, key)?.joinToString("") { byte ->
                val v = byte.toInt() and 0xFF
                HEX[v shr 4].toString() + HEX[v and 0x0F]
            }
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * 由私钥（32 字节十六进制）推导未压缩公钥，主要给单测与工具链核对曲线运算用。
     * 失败返回 `null`。
     */
    fun derivePublicKeyHex(privateKeyHex: String): String? {
        return try {
            val d = Sm2Curve.fromHex(privateKeyHex)
            require(!Sm2Curve.isZero(d) && Sm2Curve.cmp(d, Sm2Curve.N) < 0) { "私钥越界" }
            val p = Sm2Curve.toAffine(Sm2Curve.mul(Sm2Curve.G, d))
            if (p == null) {
                return null
            }
            val bytes = ByteArray(65)
            bytes[0] = 0x04
            Sm2Curve.toBytes32(p.x).copyInto(bytes, 1)
            Sm2Curve.toBytes32(p.y).copyInto(bytes, 33)
            bytes.joinToString("") { byte ->
                val v = byte.toInt() and 0xFF
                HEX[v shr 4].toString() + HEX[v and 0x0F]
            }
        } catch (t: Throwable) {
            null
        }
    }

    private val HEX = "0123456789abcdef".toCharArray()

    private fun encryptBytes(message: ByteArray, publicKey: Sm2Curve.Affine): ByteArray? {
        var attempt = 0
        while (attempt < 16) {
            attempt++
            val k = Sm2Curve.randomScalar()
            val c1 = Sm2Curve.toAffine(Sm2Curve.mul(Sm2Curve.G, k)) ?: continue
            val shared = Sm2Curve.toAffine(Sm2Curve.mul(JacPoint(publicKey.x, publicKey.y, Sm2Curve.ONE), k))
                ?: continue
            val x2 = Sm2Curve.toBytes32(shared.x)
            val y2 = Sm2Curve.toBytes32(shared.y)

            val z = ByteArray(64)
            x2.copyInto(z, 0)
            y2.copyInto(z, 32)

            val t = kdf(z, message.size)
            if (t.all { it.toInt() == 0 }) {
                continue // KDF 全零时换一个 k 重来（标准要求）
            }
            val c2 = ByteArray(message.size)
            for (i in message.indices) {
                c2[i] = (message[i].toInt() xor t[i].toInt()).toByte()
            }

            val c3Input = ByteArray(32 + message.size + 32)
            x2.copyInto(c3Input, 0)
            message.copyInto(c3Input, 32)
            y2.copyInto(c3Input, 32 + message.size)
            val c3 = Sm3.digest(c3Input)

            val out = ByteArray(65 + 32 + c2.size)
            out[0] = 0x04
            Sm2Curve.toBytes32(c1.x).copyInto(out, 1)
            Sm2Curve.toBytes32(c1.y).copyInto(out, 33)
            c3.copyInto(out, 65)
            c2.copyInto(out, 97)
            return out
        }
        return null
    }

    private fun kdf(z: ByteArray, length: Int): ByteArray {
        val out = ByteArray(length)
        var offset = 0
        var counter = 1
        while (offset < length) {
            val block = Sm3.kdfStep(z, counter)
            val take = minOf(block.size, length - offset)
            block.copyInto(out, offset, 0, take)
            offset += take
            counter++
        }
        return out
    }
}

/** Jacobian 坐标点；`z == 0` 表示无穷远点。 */
internal class JacPoint(val x: UIntArray, val y: UIntArray, val z: UIntArray) {
    val isInfinity: Boolean get() = z.all { it == 0u }

    companion object {
        fun infinity(): JacPoint = JacPoint(UIntArray(8), Sm2Curve.ONE, UIntArray(8))
    }
}

/**
 * sm2p256v1 的 256 位素域与曲线运算。
 *
 * 数值一律用 8 个 32 位 limb、小端存放。乘法先做 512 位乘积，再用「逐位长除法」
 * 归约到模 p：实现简单、没有隐藏的进位 bug，代价是每次归约 512 步，实测一次
 * 标量乘法在 JVM 上是毫秒级、在手机上也在可接受范围内（登录只跑一两次）。
 */
internal object Sm2Curve {

    class Affine(val x: UIntArray, val y: UIntArray)

    val P = fromHex("FFFFFFFEFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF00000000FFFFFFFFFFFFFFFF")
    val N = fromHex("FFFFFFFEFFFFFFFFFFFFFFFFFFFFFFFF7203DF6B21C6052B53BBF40939D54123")
    private val A = fromHex("FFFFFFFEFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF00000000FFFFFFFFFFFFFFFC")
    private val B = fromHex("28E9FA9E9D9F5E344D5A9E4BCF6509A7F39789F515AB8F92DDBCBD414D940E93")
    private val P9 = UIntArray(9).also { out -> for (i in 0 until 8) out[i] = P[i] }
    private val GX = fromHex("32C4AE2C1F1981195F9904466A39C9948FE30BBFF2660BE1715A4589334C74C7")
    private val GY = fromHex("BC3736A2F4F6779C59BDCEE36B692153D0A9877CC62A474002DF32E52139F0A0")

    val ONE = UIntArray(8).also { it[0] = 1u }
    private val TWO = UIntArray(8).also { it[0] = 2u }
    private val THREE = UIntArray(8).also { it[0] = 3u }
    private val FOUR = UIntArray(8).also { it[0] = 4u }
    private val EIGHT = UIntArray(8).also { it[0] = 8u }

    val G = JacPoint(GX, GY, ONE)

    // ---------------------------------------------------------------- 基础运算

    fun fromHex(hex: String): UIntArray {
        val clean = hex.trim().removePrefix("0x").removePrefix("0X")
        require(clean.length <= 64) { "十六进制长度超出 256 位" }
        require(clean.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) { "非法十六进制" }
        val padded = clean.padStart(64, '0')
        val out = UIntArray(8)
        for (i in 0 until 8) {
            val start = padded.length - (i + 1) * 8
            out[i] = padded.substring(start, start + 8).toLong(16).toUInt()
        }
        return out
    }

    fun toBytes32(v: UIntArray): ByteArray {
        val out = ByteArray(32)
        for (i in 0 until 8) {
            val limb = v[7 - i]
            out[i * 4] = (limb shr 24).toByte()
            out[i * 4 + 1] = (limb shr 16).toByte()
            out[i * 4 + 2] = (limb shr 8).toByte()
            out[i * 4 + 3] = limb.toByte()
        }
        return out
    }

    fun fromBytes(bytes: ByteArray): UIntArray {
        require(bytes.size <= 32) { "超过 256 位" }
        val padded = ByteArray(32)
        bytes.copyInto(padded, 32 - bytes.size)
        val out = UIntArray(8)
        for (i in 0 until 8) {
            val p = (7 - i) * 4
            out[i] = (((padded[p].toInt() and 0xFF) shl 24) or
                ((padded[p + 1].toInt() and 0xFF) shl 16) or
                ((padded[p + 2].toInt() and 0xFF) shl 8) or
                (padded[p + 3].toInt() and 0xFF)).toUInt()
        }
        return out
    }

    fun isZero(v: UIntArray): Boolean = v.all { it == 0u }

    fun cmp(a: UIntArray, b: UIntArray): Int {
        for (i in 7 downTo 0) {
            if (a[i] != b[i]) return if (a[i] > b[i]) 1 else -1
        }
        return 0
    }

    private fun bit(v: UIntArray, index: Int): Boolean =
        ((v[index shr 5] shr (index and 31)) and 1u) == 1u

    private fun add9(a: UIntArray, b: UIntArray): UIntArray {
        val out = UIntArray(9)
        var carry = 0uL
        for (i in 0 until 8) {
            val s = a[i].toULong() + b[i].toULong() + carry
            out[i] = s.toUInt()
            carry = s shr 32
        }
        out[8] = carry.toUInt()
        return out
    }

    /** a - b（9 limb），调用方保证 a >= b。 */
    private fun sub9(a: UIntArray, b: UIntArray): UIntArray {
        val out = UIntArray(9)
        var borrow = 0L
        for (i in 0 until 9) {
            var t = a[i].toLong() - b[i].toLong() - borrow
            if (t < 0) {
                t += 1L shl 32
                borrow = 1
            } else {
                borrow = 0
            }
            out[i] = t.toUInt()
        }
        return out
    }

    fun addModP(a: UIntArray, b: UIntArray): UIntArray {
        val sum = add9(a, b)
        val reduced = if (cmp9(sum, P9) >= 0) sub9(sum, P9) else sum
        return UIntArray(8) { reduced[it] }
    }

    fun subModP(a: UIntArray, b: UIntArray): UIntArray {
        val a9 = UIntArray(9)
        val b9 = UIntArray(9)
        for (i in 0 until 8) {
            a9[i] = a[i]
            b9[i] = b[i]
        }
        val diff = if (cmp9(a9, b9) >= 0) {
            sub9(a9, b9)
        } else {
            val tmp = sub9(b9, a9)
            // p - tmp
            sub9(P9, tmp)
        }
        return UIntArray(8) { diff[it] }
    }

    private fun cmp9(a: UIntArray, b: UIntArray): Int {
        for (i in 8 downTo 0) {
            if (a[i] != b[i]) return if (a[i] > b[i]) 1 else -1
        }
        return 0
    }

    private fun mulRaw(a: UIntArray, b: UIntArray): UIntArray {
        val r = UIntArray(16)
        for (i in 0 until 8) {
            var carry = 0uL
            val ai = a[i].toULong()
            for (j in 0 until 8) {
                val t = ai * b[j].toULong() + r[i + j].toULong() + carry
                r[i + j] = t.toUInt()
                carry = t shr 32
            }
            r[i + 8] = carry.toUInt()
        }
        return r
    }

    /** 512 位 → 模 p 的逐位长除归约。 */
    private fun reduce(x: UIntArray): UIntArray {
        val r = UIntArray(9)
        for (bitIndex in 511 downTo 0) {
            var carry = (x[bitIndex shr 5] shr (bitIndex and 31)) and 1u
            for (j in 0 until 9) {
                val next = r[j] shr 31
                r[j] = (r[j] shl 1) or carry
                carry = next
            }
            if (r[8] != 0u || cmp9(r, P9) >= 0) {
                val diff = sub9(r, P9)
                for (j in 0 until 9) r[j] = diff[j]
            }
        }
        return UIntArray(8) { r[it] }
    }

    fun mulModP(a: UIntArray, b: UIntArray): UIntArray = reduce(mulRaw(a, b))

    private fun sqrModP(a: UIntArray): UIntArray = mulModP(a, a)

    fun invModP(a: UIntArray): UIntArray {
        require(!isZero(a)) { "0 没有逆元" }
        val exp = subModP(P, TWO)
        var result = ONE
        var base = a
        for (i in 0 until 256) {
            if (bit(exp, i)) result = mulModP(result, base)
            base = sqrModP(base)
        }
        return result
    }

    // ---------------------------------------------------------------- 曲线运算

    fun dbl(p: JacPoint): JacPoint {
        if (p.isInfinity || isZero(p.y)) return JacPoint.infinity()
        val delta = sqrModP(p.z)
        val gamma = sqrModP(p.y)
        val beta = mulModP(p.x, gamma)
        // a = -3 的专用公式：alpha = 3 * (X - delta) * (X + delta)
        val alpha = mulModP(mulModP(subModP(p.x, delta), addModP(p.x, delta)), THREE)
        val x3 = subModP(sqrModP(alpha), mulModP(EIGHT, beta))
        val yz = addModP(p.y, p.z)
        val z3 = subModP(subModP(sqrModP(yz), gamma), delta)
        val y3 = subModP(mulModP(alpha, subModP(mulModP(FOUR, beta), x3)), mulModP(EIGHT, sqrModP(gamma)))
        return JacPoint(x3, y3, z3)
    }

    fun add(p: JacPoint, q: JacPoint): JacPoint {
        if (p.isInfinity) return q
        if (q.isInfinity) return p
        val z1z1 = sqrModP(p.z)
        val z2z2 = sqrModP(q.z)
        val u1 = mulModP(p.x, z2z2)
        val u2 = mulModP(q.x, z1z1)
        val s1 = mulModP(mulModP(p.y, q.z), z2z2)
        val s2 = mulModP(mulModP(q.y, p.z), z1z1)
        if (u1 == u2 && s1 == s2) return dbl(p)
        if (u1 == u2) return JacPoint.infinity()
        val h = subModP(u2, u1)
        val i = sqrModP(addModP(h, h))
        val j = mulModP(h, i)
        val r = addModP(subModP(s2, s1), subModP(s2, s1))
        val v = mulModP(u1, i)
        val x3 = subModP(subModP(sqrModP(r), j), addModP(v, v))
        val y3 = subModP(mulModP(r, subModP(v, x3)), mulModP(addModP(s1, s1), j))
        val zsum = addModP(p.z, q.z)
        val z3 = mulModP(subModP(subModP(sqrModP(zsum), z1z1), z2z2), h)
        return JacPoint(x3, y3, z3)
    }

    fun mul(point: JacPoint, scalar: UIntArray): JacPoint {
        var result = JacPoint.infinity()
        for (i in 255 downTo 0) {
            result = dbl(result)
            if (bit(scalar, i)) result = add(result, point)
        }
        return result
    }

    fun toAffine(p: JacPoint): Affine? {
        if (p.isInfinity) return null
        val zInv = invModP(p.z)
        val zInv2 = sqrModP(zInv)
        val x = mulModP(p.x, zInv2)
        val y = mulModP(p.y, mulModP(zInv2, zInv))
        return Affine(x, y)
    }

    /** 解析 `04||X||Y` 或 `X||Y`，并校验点在曲线上。 */
    fun parsePublicKey(hex: String): Affine {
        val clean = hex.trim().removePrefix("0x").removePrefix("0X")
        var body = clean
        if (body.length == 130) {
            require(body.startsWith("04")) { "只支持未压缩公钥" }
            body = body.substring(2)
        }
        require(body.length == 128) { "公钥长度应为 128 个十六进制字符" }
        val x = fromHex(body.substring(0, 64))
        val y = fromHex(body.substring(64))
        // y^2 == x^3 + a*x + b
        val left = sqrModP(y)
        val right = addModP(addModP(mulModP(sqrModP(x), x), mulModP(A, x)), B)
        require(cmp(left, right) == 0) { "公钥不在 sm2p256v1 曲线上" }
        return Affine(x, y)
    }

    fun randomScalar(): UIntArray {
        while (true) {
            val candidate = fromBytes(SecureRandomBytes.next(32))
            if (!isZero(candidate) && cmp(candidate, N) < 0) return candidate
        }
    }
}

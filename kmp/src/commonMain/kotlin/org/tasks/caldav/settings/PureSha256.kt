package org.tasks.caldav.settings

/**
 * Pure-Kotlin SHA-256 (FIPS 180-4) for settings-lane canonical-blob hashing (DD4).
 *
 * Deliberately platform-independent: the DD4 dirty gate and the G3 golden-vector contract both
 * require the SAME hash for the same bytes on every platform, so we take no dependency on
 * MessageDigest/CryptoKit — one implementation, one truth. Standard vectors pinned in tests.
 */
object PureSha256 {

    fun hashHex(data: ByteArray): String {
        val digest = hash(data)
        return buildString(64) {
            for (b in digest) {
                val v = b.toInt() and 0xFF
                append(HEX[v ushr 4])
                append(HEX[v and 0x0F])
            }
        }
    }

    fun hash(data: ByteArray): ByteArray {
        val h = longArrayOf(
            0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a,
            0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19,
        )
        val bitLength = data.size.toLong() * 8

        // padding: 0x80, zeros, 64-bit big-endian length; total multiple of 64
        val padded = run {
            val withMark = data.size + 1
            val blocks = ((withMark + 8 + 63) / 64)
            val out = ByteArray(blocks * 64)
            data.copyInto(out)
            out[data.size] = 0x80.toByte()
            var shift = 56
            var i = out.size - 8
            while (i < out.size) {
                out[i] = ((bitLength ushr shift) and 0xFF).toByte()
                shift -= 8
                i++
            }
            out
        }

        val w = LongArray(64)
        for (block in padded.indices step 64) {
            for (t in 0 until 16) {
                val o = block + t * 4
                w[t] = ((padded[o].toLong() and 0xFF) shl 24) or
                    ((padded[o + 1].toLong() and 0xFF) shl 16) or
                    ((padded[o + 2].toLong() and 0xFF) shl 8) or
                    (padded[o + 3].toLong() and 0xFF)
            }
            for (t in 16 until 64) {
                val s0 = rotr(w[t - 15], 7) xor rotr(w[t - 15], 18) xor (w[t - 15] ushr 3)
                val s1 = rotr(w[t - 2], 17) xor rotr(w[t - 2], 19) xor (w[t - 2] ushr 10)
                w[t] = (w[t - 16] + s0 + w[t - 7] + s1) and MASK
            }
            var a = h[0]; var b = h[1]; var c = h[2]; var d = h[3]
            var e = h[4]; var f = h[5]; var g = h[6]; var hh = h[7]
            for (t in 0 until 64) {
                val s1 = rotr(e, 6) xor rotr(e, 11) xor rotr(e, 25)
                val ch = (e and f) xor (e.inv() and MASK and g)
                val temp1 = (hh + s1 + ch + K[t] + w[t]) and MASK
                val s0 = rotr(a, 2) xor rotr(a, 13) xor rotr(a, 22)
                val maj = (a and b) xor (a and c) xor (b and c)
                val temp2 = (s0 + maj) and MASK
                hh = g; g = f; f = e; e = (d + temp1) and MASK
                d = c; c = b; b = a; a = (temp1 + temp2) and MASK
            }
            h[0] = (h[0] + a) and MASK; h[1] = (h[1] + b) and MASK
            h[2] = (h[2] + c) and MASK; h[3] = (h[3] + d) and MASK
            h[4] = (h[4] + e) and MASK; h[5] = (h[5] + f) and MASK
            h[6] = (h[6] + g) and MASK; h[7] = (h[7] + hh) and MASK
        }

        return ByteArray(32) { idx ->
            val word = h[idx / 4]
            val shift = 24 - 8 * (idx % 4)
            ((word ushr shift) and 0xFF).toByte()
        }
    }

    private fun rotr(x: Long, n: Int): Long =
        ((x ushr n) or (x shl (32 - n))) and MASK

    private const val MASK = 0xFFFF_FFFFL

    private val HEX = "0123456789abcdef".toCharArray()

    private val K = longArrayOf(
        0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
        0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
        0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
        0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
    )
}

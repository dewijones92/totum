package com.dewijones92.totum.playback.cast.airplay

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

@Suppress("TooManyFunctions", "MagicNumber")
public object AirPlayCrypto {

    private val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val P_MINUS_2: BigInteger = P.subtract(BigInteger.valueOf(2))
    private val P_MINUS_5_DIV_8: BigInteger = P.subtract(BigInteger.valueOf(5)).shiftRight(3)
    private val P_MINUS_1_DIV_4: BigInteger = P.subtract(BigInteger.ONE).shiftRight(2)
    private val SQRT_M1: BigInteger = BigInteger.valueOf(2).modPow(P_MINUS_1_DIV_4, P)
    private val A24: BigInteger = BigInteger.valueOf(121665)
    private val L: BigInteger = BigInteger.ONE.shiftLeft(252)
        .add(BigInteger("27742317777372353535851937790883648493"))
    private val D: BigInteger = BigInteger.valueOf(-121665)
        .multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P)
    private val TWO_D: BigInteger = D.shiftLeft(1).mod(P)

    private val BX: BigInteger = BigInteger(
        "15112221349535400772501151409588531511454012693041857206046113283949847762202",
    )
    private val BY: BigInteger = BigInteger.valueOf(4).multiply(BigInteger.valueOf(5).modInverse(P)).mod(P)
    private val BASE_POINT: ExtPoint = ExtPoint(BX, BY, BigInteger.ONE, BX.multiply(BY).mod(P))
    private val IDENTITY: ExtPoint = ExtPoint(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)

    private val X25519_BASE_U: ByteArray = ByteArray(32).apply { this[0] = 9 }

    private data class ExtPoint(val x: BigInteger, val y: BigInteger, val z: BigInteger, val t: BigInteger)

    public fun sha512(vararg parts: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-512")
        parts.forEach { md.update(it) }
        return md.digest()
    }

    public fun hmacSha512(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA512")
        mac.init(SecretKeySpec(key, "HmacSHA512"))
        return mac.doFinal(data)
    }

    public fun hkdfSha512(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val actualSalt = if (salt.isEmpty()) ByteArray(64) else salt
        val prk = hmacSha512(actualSalt, ikm)
        val result = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            val input = ByteArray(t.size + info.size + 1)
            System.arraycopy(t, 0, input, 0, t.size)
            System.arraycopy(info, 0, input, t.size, info.size)
            input[input.size - 1] = counter.toByte()
            t = hmacSha512(prk, input)
            val take = (length - offset).coerceAtMost(t.size)
            System.arraycopy(t, 0, result, offset, take)
            offset += take
            counter++
        }
        return result
    }

    public fun hapNonce(nonce8: ByteArray): ByteArray {
        require(nonce8.size == 8) { "HAP nonce must be 8 bytes, got ${nonce8.size}" }
        val full = ByteArray(12)
        System.arraycopy(nonce8, 0, full, 4, 8)
        return full
    }

    public fun counterNonce(counter: Long): ByteArray {
        val full = ByteArray(12)
        for (i in 0 until 8) {
            full[4 + i] = ((counter ushr (i * 8)) and 0xFFL).toByte()
        }
        return full
    }

    public fun chacha20Poly1305Encrypt(
        key: ByteArray,
        nonce: ByteArray,
        plaintext: ByteArray,
        aad: ByteArray = ByteArray(0),
    ): ByteArray {
        val fullNonce = normalizeNonce(nonce)
        val cipher = Cipher.getInstance("ChaCha20-Poly1305")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "ChaCha20"), IvParameterSpec(fullNonce))
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        return cipher.doFinal(plaintext)
    }

    public fun chacha20Poly1305Decrypt(
        key: ByteArray,
        nonce: ByteArray,
        ciphertextWithTag: ByteArray,
        aad: ByteArray = ByteArray(0),
    ): ByteArray {
        val fullNonce = normalizeNonce(nonce)
        val cipher = Cipher.getInstance("ChaCha20-Poly1305")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "ChaCha20"), IvParameterSpec(fullNonce))
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        return cipher.doFinal(ciphertextWithTag)
    }

    private fun normalizeNonce(nonce: ByteArray): ByteArray = when (nonce.size) {
        12 -> nonce
        8 -> hapNonce(nonce)
        else -> throw IllegalArgumentException("ChaCha20-Poly1305 nonce must be 8 or 12 bytes, got ${nonce.size}")
    }

    public fun x25519Base(scalar: ByteArray): ByteArray = x25519(scalar, X25519_BASE_U)

    public fun x25519(scalar: ByteArray, uBytes: ByteArray): ByteArray {
        require(scalar.size == 32 && uBytes.size == 32) { "X25519 inputs must be 32 bytes" }
        val kClamped = scalar.copyOf()
        kClamped[0] = (kClamped[0].toInt() and 248).toByte()
        kClamped[31] = (kClamped[31].toInt() and 127).toByte()
        kClamped[31] = (kClamped[31].toInt() or 64).toByte()
        val k = fromLittleEndian(kClamped)

        val uClamped = uBytes.copyOf()
        uClamped[31] = (uClamped[31].toInt() and 127).toByte()
        val x1 = fromLittleEndian(uClamped).mod(P)

        var x2 = BigInteger.ONE
        var z2 = BigInteger.ZERO
        var x3 = x1
        var z3 = BigInteger.ONE
        var swap = 0

        for (t in 254 downTo 0) {
            val kt = if (k.testBit(t)) 1 else 0
            swap = swap xor kt
            if (swap == 1) {
                val tx = x2
                x2 = x3
                x3 = tx
                val tz = z2
                z2 = z3
                z3 = tz
            }
            swap = kt

            val a = x2.add(z2).mod(P)
            val aa = a.multiply(a).mod(P)
            val b = x2.subtract(z2).mod(P)
            val bb = b.multiply(b).mod(P)
            val e = aa.subtract(bb).mod(P)
            val c = x3.add(z3).mod(P)
            val d = x3.subtract(z3).mod(P)
            val da = d.multiply(a).mod(P)
            val cb = c.multiply(b).mod(P)
            val sum = da.add(cb).mod(P)
            val diff = da.subtract(cb).mod(P)
            x3 = sum.multiply(sum).mod(P)
            z3 = x1.multiply(diff.multiply(diff).mod(P)).mod(P)
            x2 = aa.multiply(bb).mod(P)
            z2 = e.multiply(aa.add(A24.multiply(e)).mod(P)).mod(P)
        }
        if (swap == 1) {
            x2 = x3
            z2 = z3
        }
        val result = x2.multiply(z2.modPow(P_MINUS_2, P)).mod(P)
        return toLittleEndian32(result)
    }

    public fun ed25519PublicKey(seed: ByteArray): ByteArray {
        require(seed.size == 32) { "Ed25519 seed must be 32 bytes" }
        val h = sha512(seed)
        val s = clampEd25519Scalar(h)
        return encodePoint(scalarMul(s, BASE_POINT))
    }

    public fun ed25519Sign(seed: ByteArray, msg: ByteArray): ByteArray {
        require(seed.size == 32) { "Ed25519 seed must be 32 bytes" }
        val h = sha512(seed)
        val s = clampEd25519Scalar(h)
        val prefix = h.copyOfRange(32, 64)
        val pub = encodePoint(scalarMul(s, BASE_POINT))
        val r = fromLittleEndian(sha512(prefix, msg)).mod(L)
        val rEncoded = encodePoint(scalarMul(r, BASE_POINT))
        val k = fromLittleEndian(sha512(rEncoded, pub, msg)).mod(L)
        val sigS = r.add(k.multiply(s)).mod(L)
        val out = ByteArray(64)
        System.arraycopy(rEncoded, 0, out, 0, 32)
        System.arraycopy(toLittleEndian32(sigS), 0, out, 32, 32)
        return out
    }

    public fun ed25519Verify(pub: ByteArray, msg: ByteArray, sig: ByteArray): Boolean {
        if (pub.size != 32 || sig.size != 64) return false
        val aPoint = decodePoint(pub) ?: return false
        val rBytes = sig.copyOfRange(0, 32)
        val rPoint = decodePoint(rBytes) ?: return false
        val s = fromLittleEndian(sig.copyOfRange(32, 64))
        if (s >= L) return false
        val k = fromLittleEndian(sha512(rBytes, pub, msg)).mod(L)
        val lhs = scalarMul(BigInteger.valueOf(8), scalarMul(s, BASE_POINT))
        val rhs = scalarMul(BigInteger.valueOf(8), pointAdd(rPoint, scalarMul(k, aPoint)))
        val xEq = lhs.x.multiply(rhs.z).subtract(rhs.x.multiply(lhs.z)).mod(P) == BigInteger.ZERO
        val yEq = lhs.y.multiply(rhs.z).subtract(rhs.y.multiply(lhs.z)).mod(P) == BigInteger.ZERO
        return xEq && yEq
    }

    private fun clampEd25519Scalar(hash: ByteArray): BigInteger {
        val clamped = hash.copyOfRange(0, 32)
        clamped[0] = (clamped[0].toInt() and 0xF8).toByte()
        clamped[31] = (clamped[31].toInt() and 0x7F).toByte()
        clamped[31] = (clamped[31].toInt() or 0x40).toByte()
        return fromLittleEndian(clamped)
    }

    private fun pointAdd(p1: ExtPoint, p2: ExtPoint): ExtPoint {
        val a = p1.y.subtract(p1.x).multiply(p2.y.subtract(p2.x)).mod(P)
        val b = p1.y.add(p1.x).multiply(p2.y.add(p2.x)).mod(P)
        val c = p1.t.multiply(TWO_D).mod(P).multiply(p2.t).mod(P)
        val d = p1.z.shiftLeft(1).multiply(p2.z).mod(P)
        val e = b.subtract(a).mod(P)
        val f = d.subtract(c).mod(P)
        val g = d.add(c).mod(P)
        val h = b.add(a).mod(P)
        return ExtPoint(
            x = e.multiply(f).mod(P),
            y = g.multiply(h).mod(P),
            z = f.multiply(g).mod(P),
            t = e.multiply(h).mod(P),
        )
    }

    private fun scalarMul(scalar: BigInteger, point: ExtPoint): ExtPoint {
        var acc = IDENTITY
        var cur = point
        var k = scalar
        while (k.signum() > 0) {
            if (k.testBit(0)) acc = pointAdd(acc, cur)
            cur = pointAdd(cur, cur)
            k = k.shiftRight(1)
        }
        return acc
    }

    private fun encodePoint(point: ExtPoint): ByteArray {
        val zInv = point.z.modInverse(P)
        val x = point.x.multiply(zInv).mod(P)
        val y = point.y.multiply(zInv).mod(P)
        val out = toLittleEndian32(y)
        if (x.testBit(0)) {
            out[31] = (out[31].toInt() or 0x80).toByte()
        }
        return out
    }

    private fun decodePoint(bytes: ByteArray): ExtPoint? {
        if (bytes.size != 32) return null
        val sign = (bytes[31].toInt() ushr 7) and 1
        val yBytes = bytes.copyOf()
        yBytes[31] = (yBytes[31].toInt() and 0x7F).toByte()
        val y = fromLittleEndian(yBytes)
        if (y >= P) return null
        val y2 = y.multiply(y).mod(P)
        val u = y2.subtract(BigInteger.ONE).mod(P)
        val v = D.multiply(y2).add(BigInteger.ONE).mod(P)
        val v3 = v.multiply(v).mod(P).multiply(v).mod(P)
        val v7 = v3.multiply(v3).mod(P).multiply(v).mod(P)
        var x = u.multiply(v3).mod(P).multiply(u.multiply(v7).mod(P).modPow(P_MINUS_5_DIV_8, P)).mod(P)
        val check = v.multiply(x).mod(P).multiply(x).mod(P)
        if (check != u) {
            if (check != u.negate().mod(P)) return null
            x = x.multiply(SQRT_M1).mod(P)
        }
        if (x == BigInteger.ZERO && sign == 1) return null
        if ((if (x.testBit(0)) 1 else 0) != sign) x = P.subtract(x)
        return ExtPoint(x, y, BigInteger.ONE, x.multiply(y).mod(P))
    }

    private fun fromLittleEndian(bytes: ByteArray): BigInteger {
        val reversed = ByteArray(bytes.size)
        for (i in bytes.indices) reversed[i] = bytes[bytes.size - 1 - i]
        return BigInteger(1, reversed)
    }

    private fun toLittleEndian32(value: BigInteger): ByteArray {
        val big = value.toByteArray()
        val out = ByteArray(32)
        val start = if (big.size > 32 && big[0] == 0.toByte()) 1 else 0
        val count = (big.size - start).coerceAtMost(32)
        for (i in 0 until count) {
            out[i] = big[big.size - 1 - i]
        }
        return out
    }
}

@Suppress("MagicNumber")
public class SrpClient(
    private val username: String = "Pair-Setup",
    private val pin: String,
    privateKeyBytes: ByteArray? = null,
) {
    private val a: BigInteger
    public val publicKey: BigInteger

    init {
        val privBytes = privateKeyBytes ?: ByteArray(64).also { SecureRandom().nextBytes(it) }
        val candidate = BigInteger(1, privBytes).mod(N)
        a = if (candidate == BigInteger.ZERO) BigInteger.ONE else candidate
        publicKey = G.modPow(a, N)
    }

    public fun publicKeyBytes(): ByteArray = toMinimalUnsigned(publicKey)

    public class ProofResult(
        public val clientPublicKey: ByteArray,
        public val clientProof: ByteArray,
        public val expectedServerProof: ByteArray,
        public val sessionKey: ByteArray,
    ) {
        override fun toString(): String = "ProofResult(redacted)"
    }

    public fun processChallenge(salt: ByteArray, serverPublicKeyBytes: ByteArray): ProofResult {
        val b = BigInteger(1, serverPublicKeyBytes)
        require(b.mod(N) != BigInteger.ZERO) { "SRP server public key B mod N == 0" }

        val u = BigInteger(1, AirPlayCrypto.sha512(padToN(publicKey), padToN(b)))
        require(u != BigInteger.ZERO) { "SRP scrambling parameter u == 0" }

        val innerHash = AirPlayCrypto.sha512("$username:$pin".toByteArray(Charsets.UTF_8))
        val x = BigInteger(1, AirPlayCrypto.sha512(salt, innerHash))

        val gx = G.modPow(x, N)
        val base = b.subtract(K_MULTIPLIER.multiply(gx).mod(N)).mod(N)
        val exp = a.add(u.multiply(x))
        val s = base.modPow(exp, N)

        val sessionKey = AirPlayCrypto.sha512(toMinimalUnsigned(s))
        val hN = AirPlayCrypto.sha512(N_BYTES)
        val hG = AirPlayCrypto.sha512(toMinimalUnsigned(G))
        val hNxorG = ByteArray(hN.size) { i -> (hN[i].toInt() xor hG[i].toInt()).toByte() }
        val hI = AirPlayCrypto.sha512(username.toByteArray(Charsets.UTF_8))
        val aBytes = toMinimalUnsigned(publicKey)
        val bBytes = toMinimalUnsigned(b)

        val m1 = AirPlayCrypto.sha512(hNxorG, hI, salt, aBytes, bBytes, sessionKey)
        val m2 = AirPlayCrypto.sha512(aBytes, m1, sessionKey)
        return ProofResult(aBytes, m1, m2, sessionKey)
    }

    public companion object {
        private const val N_HEX =
            "FFFFFFFFFFFFFFFFC90FDAA22168C234C4C6628B80DC1CD129024E08" +
                "8A67CC74020BBEA63B139B22514A08798E3404DDEF9519B3CD3A431B" +
                "302B0A6DF25F14374FE1356D6D51C245E485B576625E7EC6F44C42E9" +
                "A637ED6B0BFF5CB6F406B7EDEE386BFB5A899FA5AE9F24117C4B1FE6" +
                "49286651ECE45B3DC2007CB8A163BF0598DA48361C55D39A69163FA8" +
                "FD24CF5F83655D23DCA3AD961C62F356208552BB9ED529077096966D" +
                "670C354E4ABC9804F1746C08CA18217C32905E462E36CE3BE39E772C" +
                "180E86039B2783A2EC07A28FB5C55DF06F4C52C9DE2BCBF695581718" +
                "3995497CEA956AE515D2261898FA051015728E5A8AAAC42DAD33170D" +
                "04507A33A85521ABDF1CBA64ECFB850458DBEF0A8AEA71575D060C7D" +
                "B3970F85A6E1E4C7ABF5AE8CDB0933D71E8C94E04A25619DCEE3D226" +
                "1AD2EE6BF12FFA06D98A0864D87602733EC86A64521F2B18177B200C" +
                "BBE117577A615D6C770988C0BAD946E208E24FA074E5AB3143DB5BFC" +
                "E0FD108E4B82D120A93AD2CAFFFFFFFFFFFFFFFF"

        public val N: BigInteger = BigInteger(N_HEX, 16)
        public val G: BigInteger = BigInteger.valueOf(5)
        internal const val N_BYTE_LENGTH: Int = 384
        internal val N_BYTES: ByteArray = padToN(N)
        internal val K_MULTIPLIER: BigInteger = BigInteger(1, AirPlayCrypto.sha512(N_BYTES, padToN(G)))

        internal fun toMinimalUnsigned(value: BigInteger): ByteArray {
            val raw = value.toByteArray()
            return if (raw.size > 1 && raw[0] == 0.toByte()) raw.copyOfRange(1, raw.size) else raw
        }

        internal fun padToN(value: BigInteger): ByteArray {
            val minimal = toMinimalUnsigned(value)
            if (minimal.size == N_BYTE_LENGTH) return minimal
            require(minimal.size < N_BYTE_LENGTH) { "value exceeds 384-byte SRP modulus" }
            val padded = ByteArray(N_BYTE_LENGTH)
            System.arraycopy(minimal, 0, padded, N_BYTE_LENGTH - minimal.size, minimal.size)
            return padded
        }
    }
}

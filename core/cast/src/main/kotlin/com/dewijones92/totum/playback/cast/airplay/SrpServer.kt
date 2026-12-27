package com.dewijones92.totum.playback.cast.airplay

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom

public class SrpServer(
    pin: String,
    private val username: String = "Pair-Setup",
    public val salt: ByteArray = randomBytes(SALT_BYTES),
    privateKeyBytes: ByteArray = randomBytes(PRIVATE_KEY_BYTES),
) {
    private val b: BigInteger = BigInteger(1, privateKeyBytes).mod(SrpClient.N)
    private val verifier: BigInteger
    private val publicKey: BigInteger

    init {
        val inner = AirPlayCrypto.sha512("$username:$pin".toByteArray(Charsets.UTF_8))
        val x = BigInteger(1, AirPlayCrypto.sha512(salt, inner))
        verifier = SrpClient.G.modPow(x, SrpClient.N)
        publicKey = SrpClient.K_MULTIPLIER.multiply(verifier).add(SrpClient.G.modPow(b, SrpClient.N)).mod(SrpClient.N)
    }

    public class Accepted(public val proof: ByteArray, public val sessionKey: ByteArray) {
        override fun toString(): String = "Accepted(redacted)"
    }

    public fun publicKeyBytes(): ByteArray = SrpClient.toMinimalUnsigned(publicKey)

    public fun judge(clientPublicKey: ByteArray, clientProof: ByteArray): Accepted? {
        val a = BigInteger(1, clientPublicKey)
        if (a >= SrpClient.N || a.signum() == 0) return null
        val u = BigInteger(1, AirPlayCrypto.sha512(SrpClient.padToN(a), SrpClient.padToN(publicKey)))
        val s = a.multiply(verifier.modPow(u, SrpClient.N)).mod(SrpClient.N).modPow(b, SrpClient.N)
        val sessionKey = AirPlayCrypto.sha512(SrpClient.toMinimalUnsigned(s))
        val hN = AirPlayCrypto.sha512(SrpClient.N_BYTES)
        val hG = AirPlayCrypto.sha512(SrpClient.toMinimalUnsigned(SrpClient.G))
        val both = ByteArray(hN.size) { i -> (hN[i].toInt() xor hG[i].toInt()).toByte() }
        val hI = AirPlayCrypto.sha512(username.toByteArray(Charsets.UTF_8))
        val expected = AirPlayCrypto.sha512(both, hI, salt, clientPublicKey, publicKeyBytes(), sessionKey)
        if (!MessageDigest.isEqual(clientProof, expected)) return null
        return Accepted(AirPlayCrypto.sha512(clientPublicKey, expected, sessionKey), sessionKey)
    }

    private companion object {
        const val SALT_BYTES = 16
        const val PRIVATE_KEY_BYTES = 32

        fun randomBytes(size: Int): ByteArray = ByteArray(size).also { SecureRandom().nextBytes(it) }
    }
}

package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.playback.cast.airplay.AirPlayCrypto
import java.security.MessageDigest

internal object TvKeys {

    fun secret(sessionKey: ByteArray, phoneId: String, tvId: String): String =
        derive(sessionKey, "pairing", "${phoneId.length}:$phoneId$tvId", SECRET_BYTES)

    fun sign(secret: String, request: String): String =
        TvWire.hex(AirPlayCrypto.hmacSha512(secret.toByteArray(), "$SIGNING$request".toByteArray()))

    fun signed(secret: String, request: String, signature: String): Boolean =
        MessageDigest.isEqual(sign(secret, request).toByteArray(), signature.toByteArray())

    fun prove(secret: String, once: String, dare: String): String =
        TvWire.hex(AirPlayCrypto.hmacSha512(secret.toByteArray(), "$PROVING$once:$dare".toByteArray()))

    fun proven(secret: String, given: TvOnce, dare: String): Boolean =
        MessageDigest.isEqual(prove(secret, given.once, dare).toByteArray(), given.proof.toByteArray())

    fun screenKey(secret: String, once: String): String =
        derive(secret.toByteArray(), "screen", once, SCREEN_KEY_BYTES)

    fun sealingKey(secret: String, to: SealedTo, purpose: SealedFor, once: String): ByteArray =
        derived(secret.toByteArray(), "sealing", "to:${to.word}:for:${purpose.word}:once:$once", SEALING_KEY_BYTES)

    private fun derive(from: ByteArray, use: String, info: String, size: Int): String =
        TvWire.hex(derived(from, use, info, size))

    private fun derived(from: ByteArray, use: String, info: String, size: Int): ByteArray =
        AirPlayCrypto.hkdfSha512(from, "totum-tv-$use".toByteArray(), info.toByteArray(), size)

    private const val SIGNING = "totum-tv-request:"
    private const val PROVING = "totum-tv-answer:"
    private const val SECRET_BYTES = 32
    private const val SCREEN_KEY_BYTES = 16
    private const val SEALING_KEY_BYTES = 32
}

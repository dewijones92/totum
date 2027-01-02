package com.dewijones92.totum.playback.cast.tv

import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal enum class SealedTo(val word: String) { THE_TV("tv"), THE_PHONE("phone") }

internal enum class SealedFor(val word: String) {
    HOME_KEY("home-key"),
    FAMILY_ORDER("family-order"),
    FAMILY_ANSWER("family-answer"),
    FAMILY_STATE("family-state"),
}

internal sealed interface Unsealed {
    class Yes(val text: String) : Unsealed

    enum class No : Unsealed { NOT_FROM_THE_PAIRED_ONE, USED_OR_TOO_OLD }
}

internal class TvSeal(
    private val secret: String,
    private val to: SealedTo,
    private val purpose: SealedFor,
) {
    fun seal(once: String, text: String): String = TvWire.hex(sealed(once, text.toByteArray()))

    fun sealed(once: String, bytes: ByteArray): ByteArray {
        val nonce = ByteArray(NONCE_BYTES).also { SecureRandom().nextBytes(it) }
        return nonce + cipher(Cipher.ENCRYPT_MODE, once, nonce).doFinal(bytes)
    }

    fun open(once: String, sealed: String, numbers: OneUseNumbers): Unsealed {
        val text = textOf(once, sealed) ?: return Unsealed.No.NOT_FROM_THE_PAIRED_ONE
        return if (numbers.use(once)) Unsealed.Yes(text) else Unsealed.No.USED_OR_TOO_OLD
    }

    private fun textOf(once: String, sealed: String): String? =
        TvWire.bytes(sealed, MOST_HEX)?.let { opened(once, it) }?.toString(Charsets.UTF_8)

    fun opened(once: String, sealed: ByteArray): ByteArray? {
        if (sealed.size < NONCE_BYTES + TAG_BYTES) return null
        return try {
            cipher(Cipher.DECRYPT_MODE, once, sealed.copyOf(NONCE_BYTES))
                .doFinal(sealed, NONCE_BYTES, sealed.size - NONCE_BYTES)
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    private fun cipher(mode: Int, once: String, nonce: ByteArray): Cipher {
        val key = SecretKeySpec(TvKeys.sealingKey(secret, to, purpose, once), "AES")
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(TAG_BYTES * Byte.SIZE_BITS, nonce))
        }
    }

    internal companion object {
        const val NONCE_BYTES = 12
        const val TAG_BYTES = 16
        const val MOST_HEX = 256 * 1024
    }
}

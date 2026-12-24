package com.dewijones92.totum.common

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

public object Pkce {
    private val random = SecureRandom()
    private val encoder = Base64.getUrlEncoder().withoutPadding()

    public fun newVerifier(): String = ByteArray(VERIFIER_BYTES).also(random::nextBytes).let(encoder::encodeToString)

    public fun challengeOf(verifier: String): String =
        encoder.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    public fun newState(): String = ByteArray(STATE_BYTES).also(random::nextBytes).let(encoder::encodeToString)

    private const val VERIFIER_BYTES = 48
    private const val STATE_BYTES = 16
}

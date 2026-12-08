package com.dewijones92.totum.playback.cast

import java.security.MessageDigest

public object ScreenAddress {

    public fun sessionFor(key: String): String =
        MessageDigest.getInstance("SHA-256").digest("$SALT$key".toByteArray()).take(SESSION_BYTES)
            .joinToString("") { "%02x".format(it) }

    internal fun prefixFor(key: String): String = "/c/${sessionFor(key)}"

    public fun pageUrl(base: String, key: String): String {
        val path = if (CastAddress.isRelay(base)) "${prefixFor(key)}/screen" else "/screen"
        return "$base$path#key=$key"
    }

    private const val SALT = "totum-screen-session:"
    private const val SESSION_BYTES = 8
}

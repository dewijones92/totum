package com.dewijones92.totum.playback.cast.tv

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import java.net.URI

/**
 * What opens the home server for this TV, and there only its own calls and streams (ADR 332). The token goes in the
 * header of a call and nowhere else, and neither it nor the address is ever logged.
 */
public class HomeKey private constructor(public val address: String, public val token: String) {

    internal fun written(): String = TvWire.json.encodeToString(Written.serializer(), Written(address, token))

    internal fun opensTheSameAs(other: HomeKey?): Boolean = address == other?.address && token == other.token

    override fun toString(): String = "HomeKey"

    @Serializable
    private data class Written(val address: String, val token: String)

    public companion object {
        private const val MOST_CHARS = 300
        private val IS_A_TOKEN = Regex("[A-Za-z0-9_-]{16,256}")
        private val THIS_DEVICE = setOf("127.0.0.1", "localhost")

        /** Null when it is no plain https address of a host, or no token. */
        public fun of(address: String, token: String): HomeKey? {
            val uri = runCatching { URI(address) }.getOrNull()?.takeIf { address.length <= MOST_CHARS } ?: return null
            val host = uri.host ?: return null
            val isPlain = address == "${uri.scheme}://$host${if (uri.port < 0) "" else ":${uri.port}"}"
            val isSafe = uri.scheme == "https" || uri.scheme == "http" && host in THIS_DEVICE
            return if (isPlain && isSafe && IS_A_TOKEN.matches(token)) HomeKey(address, token) else null
        }

        internal fun read(written: String): HomeKey? = try {
            TvWire.json.decodeFromString(Written.serializer(), written).let { of(it.address, it.token) }
        } catch (_: SerializationException) {
            null
        }
    }
}

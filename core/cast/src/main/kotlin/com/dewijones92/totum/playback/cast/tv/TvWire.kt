package com.dewijones92.totum.playback.cast.tv

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URLEncoder

public object TvWire {
    public const val SERVICE_TYPE: String = "_totum-tv._tcp"
    public const val PORT: Int = 8766
    public const val RENDERER_PORT: Int = 8767
    public const val MODEL: String = "Totum TV"
    public const val VERSION: Int = 1
    public const val OLDEST_UNDERSTOOD: Int = 1

    internal const val ABOUT = "/totum-tv/about"
    internal const val PAIR_START = "/totum-tv/pair/start"
    internal const val PAIR_FINISH = "/totum-tv/pair/finish"
    internal const val ONCE = "/totum-tv/once"
    internal const val COME = "/totum-tv/come"
    internal const val HOME = "/totum-tv/home"
    internal const val SIGNATURE = "&sig="
    internal const val STAY = "stay"

    internal val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    internal fun path(path: String, vararg query: Pair<String, String>): String = path(path, query.asList())

    internal fun path(path: String, query: List<Pair<String, String>>): String =
        path + query.joinToString("&", "?") { (name, value) -> "$name=${URLEncoder.encode(value, "UTF-8")}" }

    internal fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    internal fun bytes(hex: String?, most: Int = MAX_HEX): ByteArray? {
        if (hex.isNullOrEmpty() || hex.length % 2 != 0 || hex.length > most) return null
        return runCatching { hex.chunked(2) { it.toString().toInt(HEX).toByte() }.toByteArray() }.getOrNull()
    }

    private const val HEX = 16
    private const val MAX_HEX = 1024
}

@Serializable
public data class TvAbout(
    val id: String,
    val name: String,
    val version: Int = 1,
    val oldest: Int = 1,
    /** It can be let in to play from the home server with no phone there. */
    val home: Boolean = false,
)

@Serializable
internal data class TvPairingOffer(val attempt: String, val salt: String, val key: String)

@Serializable
internal data class TvPairingProof(val proof: String)

@Serializable
internal data class TvOnce(val once: String, val proof: String = "")

@Serializable
internal class TvNothing

@Serializable
internal data class TvNo(val why: String, val waitS: Int = 0, val triesLeft: Int = 0)

public enum class TvRefusal {
    NOT_PAIRED,
    WRONG_PIN,
    WAIT,
    BUSY,
    TOO_LATE,
    NOT_ON_SCREEN,
    NOT_UNDERSTOOD,
    TV_TOO_OLD,
    PHONE_TOO_OLD,
    CLOCK_BEHIND,
}

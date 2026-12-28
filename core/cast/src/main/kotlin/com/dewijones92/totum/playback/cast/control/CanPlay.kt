package com.dewijones92.totum.playback.cast.control

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
public enum class DecodedBy {
    @SerialName("passed-on")
    PASSED_ON,

    @SerialName("hardware")
    HARDWARE,

    @SerialName("software")
    SOFTWARE,

    @SerialName("other")
    OTHER,
}

@Serializable
public enum class Hdr {
    @SerialName("hdr10")
    HDR10,

    @SerialName("hdr10+")
    HDR10_PLUS,

    @SerialName("hlg")
    HLG,

    @SerialName("dolby-vision")
    DOLBY_VISION,
}

public sealed interface Says {
    public data class Yes(public val by: DecodedBy) : Says
    public data object No : Says
    public data object Nothing : Says
}

@Serializable
public data class CanPlay(
    public val picture: List<Picture>? = null,
    public val sound: List<Sound>? = null,
    public val hdr: Set<Hdr>? = null,
) {
    @Serializable
    public data class Picture(
        public val kind: String,
        public val by: DecodedBy = DecodedBy.OTHER,
        public val height: Int? = null,
        public val fps: Int? = null,
        public val bits: Int? = null,
    ) {
        internal fun fits(height: Int?, fps: Int?, bits: Int?): Boolean =
            height isWithin this.height && fps isWithin this.fps && bits isWithin this.bits
    }

    @Serializable
    public data class Sound(
        public val kind: String,
        public val by: DecodedBy = DecodedBy.OTHER,
        public val channels: Int? = null,
    )

    public fun picture(kind: String, height: Int? = null, fps: Int? = null, bits: Int? = null): Says =
        answer(picture?.filter { it.kind.equals(kind, ignoreCase = true) && it.fits(height, fps, bits) }?.map { it.by })

    public fun sound(kind: String, channels: Int? = null): Says = answer(
        sound?.filter { it.kind.equals(kind, ignoreCase = true) && channels isWithin it.channels }?.map { it.by },
    )

    public fun onTheWire(): String = ReceiverWords.json.encodeToString(serializer(), this)

    public companion object {
        public fun read(text: String?): CanPlay? {
            val said = ReceiverWords.parse(text) as? JsonObject ?: return null
            return CanPlay(
                picture = ReceiverWords.understood(said["picture"], Picture.serializer()),
                sound = ReceiverWords.understood(said["sound"], Sound.serializer()),
                hdr = ReceiverWords.understood(said["hdr"], Hdr.serializer())?.toSet(),
            )
        }

        private fun answer(ways: List<DecodedBy>?): Says = when {
            ways == null -> Says.Nothing
            ways.isEmpty() -> Says.No
            else -> Says.Yes(ways.min())
        }
    }
}

private infix fun Int?.isWithin(most: Int?): Boolean = this == null || most == null || this <= most

internal object ReceiverWords {
    private const val MOST_ENTRIES = 200

    val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    fun parse(text: String?): JsonElement? = try {
        text?.ifBlank { null }?.let(json::parseToJsonElement)
    } catch (_: IllegalArgumentException) {
        null
    }

    fun <T> understood(said: JsonElement?, type: KSerializer<T>): List<T>? {
        val all = said as? JsonArray ?: return null
        val known = all.take(MOST_ENTRIES).mapNotNull { one ->
            try {
                json.decodeFromJsonElement(type, one)
            } catch (_: IllegalArgumentException) {
                null
            }
        }
        return known.takeUnless { it.isEmpty() && all.isNotEmpty() }
    }
}

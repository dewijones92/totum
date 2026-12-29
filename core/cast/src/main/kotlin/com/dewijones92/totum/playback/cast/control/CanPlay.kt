package com.dewijones92.totum.playback.cast.control

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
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
    @Transient private val morePictures: Boolean = false,
    @Transient private val moreSounds: Boolean = false,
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

    public fun picture(kind: String, height: Int? = null, fps: Int? = null, bits: Int? = null): Says = answer(
        picture?.filter { it.kind.equals(kind, ignoreCase = true) && it.fits(height, fps, bits) }?.map { it.by },
        morePictures,
    )

    /** Only what was said in so many words counts. One that is silent about its bits has not said it. */
    public fun lists(kind: String, bits: Int): Boolean =
        picture.orEmpty().any { it.kind.equals(kind, ignoreCase = true) && it.bits != null && it.bits >= bits }

    public fun sound(kind: String, channels: Int? = null): Says = answer(
        sound?.filter { it.kind.equals(kind, ignoreCase = true) && channels isWithin it.channels }?.map { it.by },
        moreSounds,
    )

    public fun onTheWire(): String = ReceiverWords.json.encodeToString(serializer(), this)

    public companion object {
        public fun read(text: String?): CanPlay? {
            val said = ReceiverWords.parse(text) as? JsonObject ?: return null
            val picture = ReceiverWords.understood(said["picture"], Picture.serializer())
            val sound = ReceiverWords.understood(said["sound"], Sound.serializer())
            return CanPlay(
                picture = picture?.known,
                sound = sound?.known,
                hdr = ReceiverWords.understood(said["hdr"], Hdr.serializer())?.known?.toSet(),
                morePictures = picture?.more == true,
                moreSounds = sound?.more == true,
            )
        }

        private fun answer(ways: List<DecodedBy>?, more: Boolean): Says = when {
            ways == null -> Says.Nothing
            ways.isNotEmpty() -> Says.Yes(ways.min())
            more -> Says.Nothing
            else -> Says.No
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

    class Understood<T : Any>(val known: List<T>, val more: Boolean)

    fun <T : Any> understood(said: JsonElement?, type: KSerializer<T>): Understood<T>? {
        val all = said as? JsonArray ?: return null
        val known = all.take(MOST_ENTRIES).mapNotNull { one ->
            try {
                json.decodeFromJsonElement(type, one)
            } catch (_: IllegalArgumentException) {
                null
            }
        }
        return Understood(known, more = known.size < all.size).takeUnless { known.isEmpty() && it.more }
    }
}

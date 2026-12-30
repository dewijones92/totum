package com.dewijones92.totum.playback.cast.control

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

@Serializable
public data class CannotPlay(
    public val part: Part,
    public val why: Why = Why.OTHER,
    public val kind: String? = null,
    public val codecs: String? = null,
    public val height: Int? = null,
    public val fps: Int? = null,
    public val bits: Int? = null,
    public val hdr: Hdr? = null,
    public val channels: Int? = null,
) {
    @Serializable
    public enum class Part {
        @SerialName("picture")
        PICTURE,

        @SerialName("sound")
        SOUND,

        @SerialName("file")
        FILE,
    }

    @Serializable
    public enum class Why {
        @SerialName("no-decoder")
        NO_DECODER,

        @SerialName("too-much")
        TOO_MUCH,

        @SerialName("stopped")
        STOPPED,

        @SerialName("too-slow")
        TOO_SLOW,

        @SerialName("unreadable")
        UNREADABLE,

        @SerialName("other")
        OTHER,
    }

    public companion object {
        private const val CODECS_CHARS = 100

        public fun read(text: String?): List<CannotPlay> =
            ReceiverWords.understood(ReceiverWords.parse(text), serializer())?.known.orEmpty()

        public fun onTheWire(all: List<CannotPlay>): String = if (all.isEmpty()) {
            ""
        } else {
            val short = all.map { it.copy(codecs = it.codecs?.take(CODECS_CHARS)) }
            ReceiverWords.json.encodeToString(ListSerializer(serializer()), short)
        }
    }
}

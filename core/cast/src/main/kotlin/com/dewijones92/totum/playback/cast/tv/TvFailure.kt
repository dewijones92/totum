package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.DeviceWord

public data class TvFailure(val kind: Kind, val detail: String = "") {
    public enum class Kind {
        PICTURE,
        SOUND,
        DECODER,
        NOT_REACHED,
        NOT_THERE,
        BROKE_OFF,
        FILE,
        NOT_FROM_THE_PHONE,
        NOT_ON_SCREEN,
        OTHER,
    }

    public fun onTheWire(): String = "$MARK${kind.name}:${detail.take(DETAIL_CHARS)}"

    public companion object {
        private const val MARK = "totum-tv:"
        private const val DETAIL_CHARS = 200

        public fun read(error: String): TvFailure {
            val said = error.removePrefix(MARK)
            val kind = Kind.entries.firstOrNull { it.name == said.substringBefore(':') }
            return if (kind == null) TvFailure(Kind.OTHER, error) else TvFailure(kind, said.substringAfter(':', ""))
        }
    }
}

public enum class TvTeller(internal val tv: String) {
    THE_TV("this TV"),
    THE_PHONE("the TV"),
    ;

    internal val phone: String get() = if (this == THE_TV) "the phone" else DeviceWord.thisDevice
}

public data class TvFailureWords(val what: String, val why: String, val helps: String)

public fun TvFailure.words(by: TvTeller): TvFailureWords {
    val tv = by.tv
    val phone = by.phone
    val elsewhere = "Play it on $phone, or on another device."
    return when (kind) {
        TvFailure.Kind.PICTURE -> TvFailureWords(
            "$tv cannot show this picture",
            "it has no decoder for ${detail.ifBlank { "this kind of picture" }}",
            elsewhere,
        )
        TvFailure.Kind.SOUND -> TvFailureWords(
            "$tv cannot play this sound",
            "it has no decoder for ${detail.ifBlank { "this kind of sound" }}",
            elsewhere,
        )
        TvFailure.Kind.DECODER -> TvFailureWords(
            "$tv stopped playing it",
            "its decoder gave up on ${detail.ifBlank { "this file" }}",
            "Try it once more. $elsewhere",
        )
        TvFailure.Kind.NOT_REACHED -> TvFailureWords(
            "$tv could not fetch it",
            "$phone did not answer",
            "Are both on the same Wi-Fi, and is no VPN on $phone in the way? Then send it again.",
        )
        TvFailure.Kind.NOT_THERE -> TvFailureWords(
            "$tv could not fetch it",
            "$phone answered, but did not hand it over",
            "Send it again from $phone.",
        )
        TvFailure.Kind.BROKE_OFF -> TvFailureWords(
            "it stopped in the middle",
            "the connection to $phone broke off",
            "Send it again from $phone.",
        )
        TvFailure.Kind.FILE -> TvFailureWords(
            "$tv could not read the file",
            "the file is damaged, or of a kind $tv does not know",
            "Try it on $phone. If it does not play there either, it is damaged.",
        )
        TvFailure.Kind.NOT_FROM_THE_PHONE -> TvFailureWords(
            "$tv did not open it",
            "the file is not at an address of $phone",
            "Is Totum up to date on both?",
        )
        TvFailure.Kind.NOT_ON_SCREEN -> TvFailureWords(
            "Totum TV is not on the TV's screen",
            "the TV did not let Totum TV open by itself",
            "Open Totum TV on the TV, and send it again.",
        )
        TvFailure.Kind.OTHER -> TvFailureWords(
            "$tv could not play it",
            if (detail.isBlank()) "its player gave no reason" else "its player stopped with “$detail”",
            "Try it once more. $elsewhere",
        )
    }
}

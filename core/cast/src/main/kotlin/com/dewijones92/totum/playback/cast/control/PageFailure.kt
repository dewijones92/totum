package com.dewijones92.totum.playback.cast.control

public data class PageFailure(val kind: Kind, val detail: String = "") {
    public enum class Kind(internal val why: String, internal val helps: String) {
        FORMAT("the browser cannot play this kind of file", "Try another browser, or play it on another device."),
        FETCH("the browser could not fetch it", "Send it again. If that does not help, reload the page."),
        PICTURE("the browser could not show the picture", "Send it again, or show it on another device."),
        OTHER("the browser could not play it", "Try it once more, or play it on another device."),
    }

    public fun onTheWire(): String = "$MARK${kind.name}:$detail"

    public fun words(): WhyItFailed =
        WhyItFailed(if (detail.isBlank()) kind.why else "${kind.why} ($detail)", kind.helps)

    public companion object {
        public const val MARK: String = "cannot-play:"
        private const val DETAIL_CHARS = 200

        public fun read(error: String): PageFailure? {
            if (!error.startsWith(MARK)) return null
            val said = error.removePrefix(MARK)
            val kind = Kind.entries.firstOrNull { it.name == said.substringBefore(':') } ?: Kind.OTHER
            return PageFailure(kind, said.substringAfter(':', "").take(DETAIL_CHARS))
        }
    }
}

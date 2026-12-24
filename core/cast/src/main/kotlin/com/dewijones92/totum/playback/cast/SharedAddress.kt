package com.dewijones92.totum.playback.cast

/** What the address of a file a phone shares looks like (ADR 215), for a home server that is sent one to play. */
public object SharedAddress {

    private val SHAPE = Regex(
        """http://[^/?#@]+/p/[0-9a-f]{16}/(?:${Sharing.entries.joinToString("|") { it.stem }})\.[a-z0-9]{1,8}""",
    )

    public fun isOne(url: String): Boolean = SHAPE.matches(url)
}

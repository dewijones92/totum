package com.dewijones92.totum.innertube.channel

internal object ChannelTabParams {
    const val VIDEOS = "EgZ2aWRlb3PyBgQKAjoA"
    const val SHORTS = "EgZzaG9ydHPyBgUKA5oBAA=="
    const val STREAMS = "EgdzdHJlYW1z8gYECgJ6AA=="
    const val PLAYLISTS = "EglwbGF5bGlzdHPyBgQKAkIA"

    /**
     * The channel's Search tab. Unlike the others it takes a `query` alongside,
     * which is why searching within a channel is a browse rather than a search.
     * Verified live 2026-07-27: 27 videoRenderers for "black hole" on one channel.
     */
    const val SEARCH = "EgZzZWFyY2jyBgQKAloA"
}

package com.dewijones92.totum.cli.serve.tv

/**
 * What a Totum TV may ask of the Pi, read from the address as it came. The gate judges the same addresses before they
 * get here (`server/totum-auth/server.py`), and both are tested with `server/totum-auth/tv-addresses.json`.
 */
internal sealed interface TvAddress {
    val tv: String

    data class Screen(override val tv: String, val call: String) : TvAddress

    data class Stream(override val tv: String, val session: String, val path: String) : TvAddress

    companion object {
        const val START = "/tv"
        private const val TV = "tv-[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}"
        private const val FILE = "[A-Za-z0-9_-][A-Za-z0-9._-]{0,80}"

        /** The pieces of a live stream are the only ones two folders deep. */
        private const val LIVE_PIECE = "live/[0-9]{1,2}/(?:[0-9]{1,12}(?:\\.m4s)?|init\\.mp4)"
        private val SCREEN = Regex("$START/($TV)/screen/(hello|poll|state|do|bye)")
        private val STREAM = Regex("$START/($TV)(/c/([0-9a-f]{16,64})/(?:$FILE(?:/$FILE)?|$LIVE_PIECE))")

        fun read(asSent: String): TvAddress? {
            SCREEN.matchEntire(asSent)?.let {
                val (tv, call) = it.destructured
                return Screen(tv, call)
            }
            val (tv, path, session) = STREAM.matchEntire(asSent)?.destructured ?: return null
            return Stream(tv, session, path)
        }
    }
}

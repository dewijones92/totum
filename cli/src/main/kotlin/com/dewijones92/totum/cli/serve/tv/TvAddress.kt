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
        private val SCREEN = Regex("$START/($TV)/screen/(hello|poll|state|do|bye)")
        private val STREAM = Regex("$START/($TV)(/c/([0-9a-f]{16,64})/$FILE(?:/$FILE)?)")

        fun read(asSent: String): TvAddress? {
            SCREEN.matchEntire(asSent)?.let {
                val (_, tv, call) = it.groupValues
                return Screen(tv, call)
            }
            val (_, tv, path, session) = STREAM.matchEntire(asSent)?.groupValues ?: return null
            return Stream(tv, session, path)
        }
    }
}

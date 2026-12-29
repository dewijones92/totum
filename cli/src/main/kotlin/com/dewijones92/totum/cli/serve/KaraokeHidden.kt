package com.dewijones92.totum.cli.serve

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Whatever the Pi logs or says passes here, so that nobody reads there which karaoke song it was or where its page is
 * (ADR 330). A song keeps one short name until the next start, so it can be followed through a log.
 */
internal object KaraokeHidden {
    const val PAGE: String = "<karaoke page>"

    private const val NAMES_IT = """karaoke(?::|_|%3a)|karaoke\.totum\.invalid/|KaraokeSongId\(value="""
    private const val SALT_BYTES = 16
    private const val SHOWN_BYTES = 4

    private val salt = ByteArray(SALT_BYTES).also(SecureRandom()::nextBytes)
    private val song = Regex("(?i)($NAMES_IT)([a-z0-9-]+)")
    private val hosts = ConcurrentHashMap<String, Regex>()

    /** [host] served a page, a list or a song of it. From here on no line has it, or what follows it in an address. */
    fun host(host: String) {
        hosts.computeIfAbsent(host.lowercase()) {
            Regex("(?i)(?:https?://)?${Regex.escape(it)}[^\\s\"'<>\\\\]*")
        }
    }

    /** Leaves the songs' ids, for an answer in which a phone looks for them. */
    fun withoutPages(text: String): String = hosts.values.fold(text) { said, host -> host.replace(said, PAGE) }

    fun hide(text: String): String {
        val withoutPages = withoutPages(text)
        if (!withoutPages.contains("karaoke", ignoreCase = true)) return withoutPages
        return song.replace(withoutPages) { it.groupValues[1] + shortNameOf(it.groupValues[2]) }
    }

    private fun shortNameOf(song: String): String = MessageDigest.getInstance("SHA-256").run {
        update(salt)
        digest(song.lowercase().toByteArray()).take(SHOWN_BYTES).joinToString("") { "%02x".format(it) }
    }
}

internal fun logLine(tag: String, message: String, error: Throwable?): String =
    KaraokeHidden.hide("[$tag] $message${error?.let { " — $it" } ?: ""}")

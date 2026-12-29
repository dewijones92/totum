package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.common.HttpUrl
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

    /** Not inside another name, but also after `%2F` or the two characters `\n` of a text in JSON. */
    private const val A_NAME_BEGINS =
        """(?:(?<![\p{L}\p{N}.\\-])|(?<=%[0-9a-f]{2})|(?<=\\[nrt])|(?<=\\u[0-9a-f]{4}))"""

    /** One run and no repeated group: Java's matcher calls itself for each round of a group, and a line can be long. */
    private const val NAMES_BELOW_IT = """(?:[\p{L}\p{N}_.-]*\.)?"""
    private const val SALT_BYTES = 16
    private const val SHOWN_BYTES = 4

    private val salt = ByteArray(SALT_BYTES).also(SecureRandom()::nextBytes)
    private val song = Regex("(?i)($NAMES_IT)([a-z0-9-]+)")
    private val hosts = ConcurrentHashMap<String, Regex>()
    private val files = ConcurrentHashMap.newKeySet<String>()

    /**
     * [host] served a page, a list or a song of it. From here on no line has it, a name below it, or what follows
     * them in an address.
     */
    fun host(host: String) {
        hosts.computeIfAbsent(host.lowercase()) {
            Regex("(?i)$A_NAME_BEGINS(?:https?://)?$NAMES_BELOW_IT${Regex.escape(it)}[^\\s\"'<>\\\\]*")
        }
    }

    /**
     * [address] is a song's own file. A player on the Pi gets it only through the relay, because a player's command
     * line and its own log can be read here too.
     */
    fun file(address: String) {
        HttpUrl.parse(address)?.host?.let(::host)
        files.add(address)
    }

    fun isFile(address: String): Boolean = address in files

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

/** What nobody caught in a thread. The JVM would print it itself, past [KaraokeHidden]. */
internal fun logsWhatNobodyCaught(say: (String) -> Unit) = Thread.UncaughtExceptionHandler { thread, thrown ->
    say(logLine("crash", "nobody caught this in ${thread.name}: ${thrown.stackTraceToString()}", null))
}

internal fun logLine(tag: String, message: String, error: Throwable?): String =
    KaraokeHidden.hide("[$tag] $message${error?.let { " — $it" } ?: ""}")

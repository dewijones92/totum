package com.dewijones92.totum.cli

import com.dewijones92.totum.common.HttpUrl

/** What the user asked for. A value, so the parsing is testable without running anything. */
internal sealed interface Command {

    /** Play something: a URL, or a phrase to search for. */
    data class Play(val target: Target, val watch: Boolean) : Command

    /** Print what would play, and why, without playing it. */
    data class Resolve(val target: Target, val json: Boolean) : Command

    /** List what a phrase finds. */
    data class Search(val query: String, val limit: Int) : Command

    data class Help(val reason: String? = null) : Command
    data object Version : Command

    /** Reports whether the machine has what this needs, and what to do if not. */
    data object Doctor : Command

    data class Serve(val port: Int) : Command

    data class AiServe(val port: Int) : Command

    data class Sidecars(val files: List<String>) : Command

    data class AirPlayPair(val device: String, val pin: String?) : Command

    data class WebOsPair(val device: String, val pin: String?) : Command

    data class AskStateCheck(
        val backup: String,
        val questions: List<String>,
        val events: String?,
        val packOut: String?,
    ) : Command

    data class LibraryTidyShows(val apply: Boolean) : Command

    data class FileCheck(
        val listing: String,
        val samples: Int,
        val seed: Int,
        val rulesOnly: Boolean,
        val out: String?,
        val tries: List<String> = emptyList(),
    ) : Command
}

/** A URL to play, or words to search for. Told apart once, here. */
internal sealed interface Target {
    data class Url(val url: HttpUrl) : Target
    data class Query(val text: String) : Target
}

/**
 * Turns arguments into a [Command].
 *
 * Hand-rolled rather than a parser library, deliberately: five flags do not justify a dependency
 * in a tool whose whole appeal is that it starts instantly, and the shape is small enough to
 * state exhaustively in tests.
 */
internal fun parse(args: List<String>): Command {
    val words = args.filterNot { it.startsWith("-") }
    val flags = args.filter { it.startsWith("-") }.toSet()
    if (flags.any { it in HELP_FLAGS }) return Command.Help()
    if (flags.any { it in VERSION_FLAGS }) return Command.Version
    return command(words, flags)
}

private fun command(words: List<String>, flags: Set<String>): Command {
    val name = words.firstOrNull() ?: return Command.Help()
    val rest = words.drop(1)
    PLAIN[name]?.let { return it }
    homeServer(name, rest, flags)?.let { return it }
    return when (name) {
        "play" -> rest.play(flags, "play")
        "resolve" -> rest.asTarget()?.let { Command.Resolve(it, json = "--json" in flags) }
            ?: Command.Help("resolve needs a URL or something to search for")
        "search" -> rest.joinToString(" ").ifBlank { null }
            ?.let { Command.Search(it, limitFrom(flags)) }
            ?: Command.Help("search needs something to search for")
        // No sub-command: `totum <url>` and `totum jazz live stream` both mean play. The
        // shortest thing you can type should be the thing you do most.
        else -> words.play(flags, name)
    }
}

private fun homeServer(name: String, rest: List<String>, flags: Set<String>): Command? = when (name) {
    "serve" -> Command.Serve(portFrom(flags))
    "ai-serve" -> Command.AiServe(portFrom(flags, AI_PORT))
    "sidecars" -> Command.Sidecars(rest)
    "airplay-pair" -> rest.joinToString(" ").ifBlank { null }
        ?.let { Command.AirPlayPair(it, flagValue(flags, "--pin=")) }
        ?: Command.Help("airplay-pair needs the device's name (as in TOTUM_AIRPLAY_TARGETS) or its address")
    "webos-pair" -> rest.joinToString(" ").ifBlank { null }
        ?.let { Command.WebOsPair(it, flagValue(flags, "--pin=")) }
        ?: Command.Help("webos-pair needs the TV's name (as in TOTUM_WEBOS_TARGETS)")
    "library" -> library(rest, flags)
    "file-check" -> fileCheck(rest, flags)
    "ask-state-check" -> askStateCheck(rest, flags)
    else -> null
}

private fun List<String>.play(flags: Set<String>, named: String): Command =
    asTarget()?.let { Command.Play(it, watch = "--watch" in flags) }
        ?: Command.Help(
            if (named == "play") "play needs a URL or something to search for" else "unknown command: $named",
        )

/**
 * A single argument that parses as a URL is one; anything else is words to search for.
 *
 * By SHAPE rather than by a flag, because nobody types `--url`. The consequence worth knowing:
 * a search phrase that happens to be a bare URL is treated as that URL, which is what a person
 * pasting a link means every time.
 */
private fun List<String>.asTarget(): Target? {
    val phrase = joinToString(" ").trim().ifBlank { null } ?: return null
    val single = singleOrNull()?.let(HttpUrl::parse)
    return if (single != null) Target.Url(single) else Target.Query(phrase)
}

private fun limitFrom(flags: Set<String>): Int =
    flags.firstOrNull { it.startsWith("--limit=") }
        ?.removePrefix("--limit=")
        ?.toIntOrNull()
        ?.coerceIn(1, MAX_RESULTS)
        ?: DEFAULT_RESULTS

private fun library(rest: List<String>, flags: Set<String>): Command = when (rest.firstOrNull()) {
    "tidy-shows" -> Command.LibraryTidyShows(apply = "--apply" in flags)
    else -> Command.Help("library needs a sub-command: tidy-shows [--apply]")
}

private fun fileCheck(rest: List<String>, flags: Set<String>): Command {
    val listing = rest.firstOrNull() ?: return Command.Help("file-check needs a listing file")
    return Command.FileCheck(
        listing,
        intFlag(flags, "--samples=") ?: DEFAULT_SAMPLES,
        intFlag(flags, "--seed=") ?: 1,
        "--rules" in flags,
        flags.firstOrNull { it.startsWith("--out=") }?.removePrefix("--out="),
        flags.filter { it.startsWith("--try=") }.map { it.removePrefix("--try=") },
    )
}

private fun askStateCheck(rest: List<String>, flags: Set<String>): Command {
    val backup = rest.firstOrNull() ?: return Command.Help("ask-state-check needs a backup file")
    return Command.AskStateCheck(
        backup,
        rest.drop(1),
        flags.firstOrNull { it.startsWith("--events=") }?.removePrefix("--events="),
        flags.firstOrNull { it.startsWith("--pack-out=") }?.removePrefix("--pack-out="),
    )
}

private fun flagValue(flags: Set<String>, prefix: String): String? =
    flags.firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix)?.takeIf { it.isNotBlank() }

private fun intFlag(flags: Set<String>, prefix: String): Int? =
    flags.firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix)?.toIntOrNull()

private fun portFrom(flags: Set<String>, default: Int = DEFAULT_PORT): Int =
    flags.firstOrNull { it.startsWith("--port=") }?.removePrefix("--port=")?.toIntOrNull() ?: default

private val HELP_FLAGS = setOf("-h", "--help")
private val VERSION_FLAGS = setOf("-V", "--version")
private const val DEFAULT_RESULTS = 10
private const val MAX_RESULTS = 50
private const val DEFAULT_PORT = 8770
private const val DEFAULT_SAMPLES = 40
private val PLAIN: Map<String, Command> = mapOf(
    "help" to Command.Help(),
    "version" to Command.Version,
    "doctor" to Command.Doctor
)
private const val AI_PORT = 8780

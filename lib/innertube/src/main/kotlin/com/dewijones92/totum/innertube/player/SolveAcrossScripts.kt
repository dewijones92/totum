package com.dewijones92.totum.innertube.player

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.CancellationException

private const val NANOS_PER_MILLI = 1_000_000L

internal suspend fun solveAcrossScripts(
    kind: String,
    challenges: List<String>,
    playerUrls: List<String>,
    solve: suspend (List<String>, String) -> Map<String, String>,
): Map<String, String> {
    val solved = LinkedHashMap<String, String>()
    for ((index, url) in playerUrls.withIndex()) {
        val remaining = challenges.filterNot { it in solved }
        if (remaining.isEmpty()) break
        val started = System.nanoTime()
        val answers = askOnce(kind, remaining, url, solve)
        val took = (System.nanoTime() - started) / NANOS_PER_MILLI
        Diag.log(
            "resolve",
            "dewidebug solving $kind(s): ${scriptName(url)} answered ${answers.size} of ${remaining.size} " +
                "in ${took}ms",
        )
        solved += answers
        val left = challenges.count { it !in solved }
        val next = playerUrls.getOrNull(index + 1)
        if (left > 0 && next != null) {
            Diag.log(
                "resolve",
                "dewidebug solving $kind(s): ${scriptName(url)} left $left of ${challenges.size} unsolved, " +
                    "trying ${scriptName(next)}",
            )
        }
    }
    val left = challenges.count { it !in solved }
    if (left > 0) {
        Diag.log(
            "resolve",
            "dewidebug solving $kind(s): $left of ${challenges.size} still unsolved after " +
                "${playerUrls.size} script(s): ${playerUrls.joinToString { scriptName(it) }}",
        )
    }
    return solved
}

@Suppress("TooGenericExceptionCaught")
private suspend fun askOnce(
    kind: String,
    challenges: List<String>,
    playerUrl: String,
    solve: suspend (List<String>, String) -> Map<String, String>,
): Map<String, String> = try {
    solve(challenges, playerUrl)
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Diag.warn("resolve", "could not solve ${challenges.size} $kind(s) with ${scriptName(playerUrl)}", e)
    emptyMap()
}

private val SCRIPT = Regex("""/s/player/([^/]+)/.*/([^/]+)$""")

internal fun scriptName(playerUrl: String): String =
    SCRIPT.find(playerUrl)?.let { "${it.groupValues[1]}/${it.groupValues[2]}" } ?: playerUrl

package com.dewijones92.totum.data.pictures

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.writeTextReplacing
import java.io.File
import java.io.IOException

public enum class PictureProblem(public val label: String, internal val kept: Boolean) {
    GONE("the link says it is gone", kept = true),
    TOO_BIG("too big to save", kept = true),
    NOT_A_PICTURE("the answer was not a picture", kept = true),
    REFUSED("the server refused", kept = true),
    LINK("the network failed", kept = false),
    NOT_WRITTEN("could not be written", kept = false),
    WAITS_FOR_WIFI("too big for mobile data", kept = false),
}

internal data class PictureFailure(val problem: PictureProblem, val attempts: Int, val nextAtMs: Long)

internal class PictureFailures(private val file: File, private val now: () -> Long) {

    private val held: MutableMap<String, PictureFailure> by lazy { read() }

    @Synchronized
    fun of(link: PictureLink): PictureFailure? = held[link.linkHash]

    @Synchronized
    fun note(link: PictureLink, problem: PictureProblem): PictureFailure {
        val attempts = (held[link.linkHash]?.takeIf { it.problem == problem }?.attempts ?: 0) + 1
        val failure = PictureFailure(problem, attempts, nextTryAt(problem, attempts))
        held[link.linkHash] = failure
        if (problem.kept) write()
        return failure
    }

    @Synchronized
    fun forget(link: PictureLink) {
        if (held.remove(link.linkHash)?.problem?.kept == true) write()
    }

    @Synchronized
    fun forgetWhatTheNetworkCaused() {
        held.values.removeAll { !it.problem.kept }
    }

    @Synchronized
    fun links(): Set<String> = held.keys.toSet()

    @Synchronized
    fun forgetAll(links: Set<String>) {
        val before = held.values.count { it.problem.kept }
        held.keys.removeAll(links)
        if (held.values.count { it.problem.kept } != before) write()
    }

    private fun nextTryAt(problem: PictureProblem, attempts: Int): Long = when (problem) {
        PictureProblem.GONE, PictureProblem.TOO_BIG, PictureProblem.WAITS_FOR_WIFI -> NEVER
        PictureProblem.NOT_A_PICTURE -> now() + doubling(DAY_MS, attempts, MONTH_MS)
        PictureProblem.REFUSED -> now() + doubling(HOUR_MS, attempts, WEEK_MS)
        PictureProblem.LINK, PictureProblem.NOT_WRITTEN -> now() + doubling(MINUTE_MS, attempts, HOUR_MS)
    }

    private fun doubling(first: Long, attempts: Int, most: Long): Long =
        (first shl (attempts - 1).coerceIn(0, MOST_DOUBLINGS)).coerceAtMost(most)

    private fun read(): MutableMap<String, PictureFailure> {
        if (!file.exists()) return mutableMapOf()
        return try {
            file.readLines().mapNotNull(::parse).toMap(mutableMapOf())
        } catch (failure: IOException) {
            Diag.warn(TAG, "dewidebug saved pictures: the list of failed links could not be read", failure)
            mutableMapOf()
        }
    }

    private fun parse(line: String): Pair<String, PictureFailure>? {
        val parts = line.split('\t')
        if (parts.size != FIELDS) return null
        val problem = PictureProblem.entries.firstOrNull { it.name == parts[1] } ?: return null
        val attempts = parts[2].toIntOrNull() ?: return null
        val nextAtMs = parts[FIELDS - 1].toLongOrNull() ?: return null
        return parts[0] to PictureFailure(problem, attempts, nextAtMs)
    }

    private fun write() {
        val lines = held.filterValues { it.problem.kept }
            .map { (link, failure) -> "$link\t${failure.problem.name}\t${failure.attempts}\t${failure.nextAtMs}" }
        try {
            file.writeTextReplacing(lines.joinToString("\n"))
        } catch (failure: IOException) {
            Diag.warn(TAG, "dewidebug saved pictures: the list of failed links could not be saved", failure)
        }
    }

    internal companion object {
        const val NEVER = Long.MAX_VALUE
        private const val TAG = "download"
        private const val FIELDS = 4
        private const val MOST_DOUBLINGS = 20
        private const val MINUTE_MS = 60_000L
        private const val HOUR_MS = 60 * MINUTE_MS
        private const val DAY_MS = 24 * HOUR_MS
        private const val WEEK_MS = 7 * DAY_MS
        private const val MONTH_MS = 30 * DAY_MS
    }
}

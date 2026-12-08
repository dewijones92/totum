package com.dewijones92.totum.ytdlp.rescue

/** The yt-dlp and solver library an app was built with: the pair that is used first, always. */
public data class BundledPair(val ytDlp: String, val solver: String)

/** Date-style dotted versions ("2026.12.6" and yt-dlp's own "2026.12.06" are the same release). */
public object YtDlpVersions {

    private val digits = Regex("""\d+""")

    public fun compare(a: String, b: String): Int {
        val left = numbers(a)
        val right = numbers(b)
        for (i in 0 until maxOf(left.size, right.size)) {
            val byPart = (left.getOrElse(i) { 0 }).compareTo(right.getOrElse(i) { 0 })
            if (byPart != 0) return byPart
        }
        return 0
    }

    public fun isNewer(candidate: String, than: String): Boolean = compare(candidate, than) > 0

    private fun numbers(version: String): List<Int> = digits.findAll(version).map { it.value.toInt() }.toList()
}

/** A downloaded yt-dlp waiting to be used: its version and the version of the solver it brought, if it brought one. */
public data class RescueCandidate(val version: String, val solverVersion: String?)

/** What to do at start with a rescue yt-dlp found in the cache. */
public sealed interface StartDecision {
    public val why: String

    /** Not used: the bundled pair runs. */
    public data class Drop(override val why: String) : StartDecision

    /** Worth activating, subject to the bridge's own check that yt-dlp accepts the solver it will run with. */
    public data class Try(override val why: String) : StartDecision
}

public object RescuePolicy {

    /**
     * The bundled pair is used first. A downloaded yt-dlp is used only when it is newer than the
     * bundled one AND the solver library it would run with (its own wheel, else the bundled one) is
     * one it accepts; anything else is dropped and the bundled pair runs.
     */
    public fun atStart(bundled: BundledPair, update: RescueCandidate, requiredSolver: String?): StartDecision {
        if (!YtDlpVersions.isNewer(update.version, bundled.ytDlp)) {
            return StartDecision.Drop(
                "the bundled yt-dlp ${bundled.ytDlp} is equal to or newer than the downloaded ${update.version}",
            )
        }
        if (requiredSolver == null) {
            return StartDecision.Drop("cannot tell which ${YtDlpSolver.PROJECT} yt-dlp ${update.version} needs")
        }
        val running = update.solverVersion ?: bundled.solver
        val from = if (update.solverVersion != null) "its own wheel" else "the bundled one"
        if (!YtDlpSolver.accepts(requiredSolver, running)) {
            return StartDecision.Drop(
                "yt-dlp ${update.version} needs ${YtDlpSolver.PROJECT} $requiredSolver " +
                    "but would run with $running ($from)",
            )
        }
        return StartDecision.Try(
            "downloaded yt-dlp ${update.version} is newer than the bundled ${bundled.ytDlp} and accepts " +
                "${YtDlpSolver.PROJECT} $running ($from, needs $requiredSolver)",
        )
    }
}

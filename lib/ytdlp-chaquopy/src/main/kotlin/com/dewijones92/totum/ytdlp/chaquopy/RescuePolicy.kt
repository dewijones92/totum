package com.dewijones92.totum.ytdlp.chaquopy

/** The yt-dlp and solver library the app was built with: the pair that is used first, always. */
internal data class BundledPair(val ytDlp: String, val solver: String) {
    companion object {
        fun fromBuild(): BundledPair = BundledPair(BuildConfig.BUNDLED_YT_DLP, BuildConfig.BUNDLED_YT_DLP_EJS)
    }
}

/** Date-style dotted versions ("2026.12.6" and yt-dlp's own "2026.12.06" are the same release). */
internal object YtDlpVersions {

    fun compare(a: String, b: String): Int {
        val left = numbers(a)
        val right = numbers(b)
        for (i in 0 until maxOf(left.size, right.size)) {
            val byPart = (left.getOrElse(i) { 0 }).compareTo(right.getOrElse(i) { 0 })
            if (byPart != 0) return byPart
        }
        return 0
    }

    fun isNewer(candidate: String, than: String): Boolean = compare(candidate, than) > 0

    private val digits = Regex("""\d+""")

    private fun numbers(version: String): List<Int> = digits.findAll(version).map { it.value.toInt() }.toList()
}

/** What to do at start with a rescue yt-dlp found in the cache. */
internal sealed interface StartDecision {
    val why: String

    /** Not used: the bundled pair runs. */
    data class Drop(override val why: String) : StartDecision

    /** Worth activating, subject to the bridge's own check that yt-dlp accepts the solver it will run with. */
    data class Try(override val why: String) : StartDecision
}

internal object RescuePolicy {

    /**
     * The bundled pair is used first. A downloaded yt-dlp is used only when it is newer than the
     * bundled one AND the solver library it would run with (its own wheel, else the bundled one) is
     * one it accepts; anything else is dropped and the bundled pair runs.
     */
    fun atStart(bundled: BundledPair, update: CachedUpdate, requiredSolver: String?): StartDecision {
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

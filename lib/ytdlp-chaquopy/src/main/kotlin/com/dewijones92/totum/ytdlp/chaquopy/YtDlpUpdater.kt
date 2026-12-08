package com.dewijones92.totum.ytdlp.chaquopy

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.ytdlp.ExtractionResult
import com.dewijones92.totum.ytdlp.YtDlpEngine
import com.dewijones92.totum.ytdlp.rescue.BundledPair
import com.dewijones92.totum.ytdlp.rescue.RescuePolicy
import com.dewijones92.totum.ytdlp.rescue.RescueWatch
import com.dewijones92.totum.ytdlp.rescue.RescueWatchingEngine
import com.dewijones92.totum.ytdlp.rescue.StartDecision
import com.dewijones92.totum.ytdlp.rescue.YtDlpSolver
import com.dewijones92.totum.ytdlp.rescue.YtDlpVersions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

/**
 * Supplies a rescue yt-dlp. The yt-dlp bundled in the app, with the solver library it was built
 * beside, is always used first. A newer one is fetched from PyPI only when [RescueWatchingEngine] has seen
 * the bundled one failing on YouTube, and [ChaquopyYtDlpEngine] activates it on the next start only
 * if it is newer than the bundled one and its solver is acceptable; it is kept only once
 * [proveRescue] has seen it extract a known video.
 *
 * Fail-safe by construction: every failure path leaves the bundled yt-dlp in charge, a wheel is only
 * installed after its PyPI-published SHA-256 verifies, and a yt-dlp whose solver library cannot be
 * supplied is not installed.
 */
public class YtDlpUpdater internal constructor(
    private val client: OkHttpClient,
    private val cache: YtDlpUpdateCache,
    private val bundled: BundledPair,
) {
    public constructor(client: OkHttpClient, cacheDir: File) :
        this(client, YtDlpUpdateCache(cacheDir), bundledPairFromBuild())

    /**
     * Wraps [engine] in the shared [RescueWatchingEngine], recording a wanted rescue in this cache and
     * calling [onWanted]; [rescueInUse] says which downloaded version the engine really runs.
     */
    public fun watching(engine: YtDlpEngine, rescueInUse: () -> String?, onWanted: () -> Unit): YtDlpEngine =
        RescueWatchingEngine(
            engine,
            RescueWatch(cache, "the bundled yt-dlp ${bundled.ytDlp}", onWanted),
            rescueInUse,
        )

    private class Solver(val version: String, val wheel: ByteArray?)

    /**
     * Fetches a rescue yt-dlp if (and only if) the bundled one was seen failing. Returns true when a
     * rescue was installed (takes effect next start). Never throws; every decision is logged.
     */
    public suspend fun fetchRescueIfWanted(): Boolean = withContext(Dispatchers.IO) {
        runCatching { fetch() }
            .onFailure {
                if (it is CancellationException) throw it
                Diag.warn("engine", "dewidebug rescue fetch failed, the bundled yt-dlp stays in charge", it)
            }
            .getOrDefault(false)
    }

    /**
     * If this run is using an unproven rescue yt-dlp, extracts the known video with it (through
     * [extract], the app's own gated engine) and keeps or rejects it on the answer. [activeVersion]
     * says which rescue version this process really activated.
     */
    public suspend fun proveRescue(
        extract: suspend (HttpUrl) -> ExtractionResult,
        activeVersion: () -> String?,
    ) {
        val update = cache.activeUpdate() ?: return
        if (cache.isProven(update.version)) {
            Diag.log("engine", "dewidebug rescue yt-dlp ${update.version} was proven earlier; nothing to check")
            return
        }
        val required = runCatching { YtDlpSolver.requiredBy(update.wheel.readBytes()) }.getOrNull()
        val decision = RescuePolicy.atStart(bundled, update.candidate(), required)
        if (decision is StartDecision.Drop) {
            Diag.log("engine", "dewidebug rescue self-check not needed: ${decision.why}")
            return
        }
        RescueProof.run(cache, update, activeVersion, extract)
    }

    private fun fetch(): Boolean {
        val wanted = cache.rescueWanted()
        if (wanted == null) {
            Diag.log(
                "engine",
                "dewidebug no rescue wanted: the bundled yt-dlp ${bundled.ytDlp} (yt-dlp-ejs ${bundled.solver}) " +
                    "is in charge; PyPI not asked",
            )
            return false
        }
        val release = release(PyPiYtDlp.JSON_URL, "yt-dlp") ?: return false
        Diag.log(
            "engine",
            "dewidebug rescue fetch: wanted because [$wanted]; bundled=${bundled.ytDlp}/${bundled.solver}, " +
                "PyPI has ${release.version}, cached yt-dlp=${cache.cachedVersion()} " +
                "cached solver=${cache.cachedSolverVersion()}",
        )
        val skip = whyNotNeeded(release.version)
        if (skip != null) {
            Diag.log("engine", "dewidebug rescue fetch skipped: $skip")
            return false
        }
        return download(release, "yt-dlp")?.let { install(release, it) } ?: false
    }

    private fun install(release: YtDlpRelease, wheel: ByteArray): Boolean {
        val required = YtDlpSolver.requiredBy(wheel)
        if (required == null) {
            Diag.warn(
                "engine",
                "dewidebug rescue yt-dlp ${release.version} not installed: " +
                    "cannot tell which ${YtDlpSolver.PROJECT} it needs",
            )
            return false
        }
        val solver = solverFor(required, release.version) ?: return false
        if (solver.wheel != null) {
            cache.installSolver(solver.version, solver.wheel)
        } else if (solver.version == bundled.solver) {
            cache.dropSolver()
        }
        cache.install(release.version, wheel)
        Diag.log(
            "engine",
            "dewidebug rescue yt-dlp ${release.version} installed, unproven: it needs " +
                "${YtDlpSolver.PROJECT} $required, will run with ${solver.version} " +
                "(${if (solver.wheel == null) "bundled or cached" else "downloaded"}); " +
                "it is used from the next start and kept only if it extracts a known video",
        )
        return true
    }

    private fun whyNotNeeded(version: String): String? = when {
        !YtDlpVersions.isNewer(version, bundled.ytDlp) ->
            "PyPI's latest $version is not newer than the bundled ${bundled.ytDlp}, " +
                "so there is nothing better to fall back on"
        cache.isRejected(version) -> "$version was rejected earlier and is never tried again"
        cache.cachedVersion() == version -> "$version is already cached"
        else -> null
    }

    private fun solverFor(required: String, ytDlpVersion: String): Solver? {
        if (YtDlpSolver.accepts(required, bundled.solver)) return Solver(bundled.solver, null)
        cache.cachedSolverVersion()?.takeIf { YtDlpSolver.accepts(required, it) }?.let { return Solver(it, null) }
        val release = release(PyPiYtDlp.jsonUrl(YtDlpSolver.PROJECT, required), YtDlpSolver.PROJECT)
        if (release == null || !YtDlpSolver.accepts(required, release.version)) {
            Diag.warn(
                "engine",
                "dewidebug rescue yt-dlp $ytDlpVersion not installed: it needs ${YtDlpSolver.PROJECT} $required, " +
                    "PyPI gave ${release?.version ?: "nothing"}, bundled solver=${bundled.solver} " +
                    "cached solver=${cache.cachedSolverVersion()}",
            )
            return null
        }
        return download(release, YtDlpSolver.PROJECT)?.let { Solver(release.version, it) }
    }

    private fun release(jsonUrl: String, what: String): YtDlpRelease? {
        val json = get(jsonUrl)
        if (json == null) {
            Diag.warn("engine", "dewidebug $what rescue fetch: PyPI did not answer for $jsonUrl")
            return null
        }
        return PyPiYtDlp.parse(json).also {
            if (it == null) Diag.warn("engine", "dewidebug $what rescue fetch: no universal wheel in $jsonUrl")
        }
    }

    private fun download(release: YtDlpRelease, what: String): ByteArray? {
        val bytes = getBytes(release.wheelUrl)
        if (bytes == null) {
            Diag.warn("engine", "dewidebug $what ${release.version} not installed: the wheel did not download")
            return null
        }
        if (sha256(bytes) != release.sha256.lowercase()) {
            Diag.warn("engine", "dewidebug $what ${release.version} not installed: the wheel's SHA-256 did not verify")
            return null
        }
        return bytes
    }

    private fun get(url: String): String? =
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (response.isSuccessful) response.body.string() else null
        }

    private fun getBytes(url: String): ByteArray? =
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (response.isSuccessful) response.body.bytes() else null
        }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
}

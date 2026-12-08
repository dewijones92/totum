package com.dewijones92.totum.ytdlp.chaquopy

import com.dewijones92.totum.ytdlp.rescue.BundledPair
import com.dewijones92.totum.ytdlp.rescue.RescueCandidate
import com.dewijones92.totum.ytdlp.rescue.RescueLedger
import java.io.File

/** The pair this build bundles, from the catalog pins. */
internal fun bundledPairFromBuild(): BundledPair =
    BundledPair(BuildConfig.BUNDLED_YT_DLP, BuildConfig.BUNDLED_YT_DLP_EJS)

/** A cached rescue yt-dlp wheel, with the solver library wheel that goes with it when one was needed. */
internal data class CachedUpdate(val wheel: File, val solver: File?, val version: String, val solverVersion: String?) {
    fun candidate(): RescueCandidate = RescueCandidate(version, solverVersion)
}

/**
 * The on-disk store of runtime-downloaded rescue wheels and the state around them. Pure file
 * logic (no network, no Python): the [YtDlpUpdater] writes into it, [ChaquopyYtDlpEngine]
 * reads the cached update from it. At most one yt-dlp wheel and one solver wheel are kept.
 * Also remembered: that the bundled yt-dlp was seen failing (a rescue is wanted), which
 * release passed its self-check, and which one was rejected and must not be fetched again.
 */
@Suppress("TooManyFunctions")
internal class YtDlpUpdateCache(private val dir: File) : RescueLedger {

    private val ytDlp = Slot("yt_dlp-")
    private val solver = Slot("yt_dlp_ejs-")

    /** The yt-dlp wheel to consider, with its solver wheel, or null if none is cached. */
    fun activeUpdate(): CachedUpdate? = ytDlp.newest()?.let { wheel ->
        val solverWheel = solver.newest()
        CachedUpdate(wheel, solverWheel, ytDlp.versionOf(wheel), solverWheel?.let(solver::versionOf))
    }

    /** Absolute path of the cached yt-dlp wheel, or null if none. */
    fun activeWheelPath(): String? = ytDlp.newest()?.absolutePath

    /** Absolute path of the cached solver wheel, or null if none. */
    fun activeSolverWheelPath(): String? = solver.newest()?.absolutePath

    /** Version of the cached yt-dlp wheel, or null if none. */
    fun cachedVersion(): String? = ytDlp.newest()?.let(ytDlp::versionOf)

    /** Version of the cached solver wheel, or null if none. */
    fun cachedSolverVersion(): String? = solver.newest()?.let(solver::versionOf)

    /** Store [bytes] as the yt-dlp wheel for [version], atomically, replacing any older wheel. */
    fun install(version: String, bytes: ByteArray): File = ytDlp.install(version, bytes)

    /** Store [bytes] as the solver wheel for [version], atomically, replacing any older one. */
    fun installSolver(version: String, bytes: ByteArray): File = solver.install(version, bytes)

    /** Removes any cached solver wheel, so the rescue yt-dlp runs with the bundled solver library. */
    fun dropSolver() {
        solver.newest()?.let { delete(it.absolutePath) }
    }

    /** Why a rescue is wanted (the bundled yt-dlp was seen failing), or null when none is. */
    override fun rescueWanted(): String? = state(WANTED)

    override fun wantRescue(reason: String): Boolean {
        if (rescueWanted() != null) return false
        writeState(WANTED, reason)
        return true
    }

    override fun clearRescueWanted() {
        File(dir, WANTED).delete()
    }

    override fun retireRescue(version: String, reason: String): Boolean {
        val update = activeUpdate()?.takeIf { it.version == version } ?: return false
        reject(update)
        return true
    }

    fun isProven(version: String): Boolean = state(PROVEN) == version

    fun markProven(version: String) = writeState(PROVEN, version)

    fun isRejected(version: String): Boolean = state(REJECTED) == version

    fun delete(path: String) {
        File(path).delete()
    }

    /** Drops an update that is not to be used, keeping no memory of it: the bundled yt-dlp has overtaken it. */
    fun discard(update: CachedUpdate) {
        delete(update.wheel.absolutePath)
        update.solver?.let { delete(it.absolutePath) }
        File(dir, PROVEN).delete()
    }

    /** Drops an update that failed when used, and remembers the release so it is never fetched again. */
    fun reject(update: CachedUpdate) {
        writeState(REJECTED, update.version)
        discard(update)
    }

    private fun state(name: String): String? = File(dir, name).takeIf { it.isFile }?.readText()?.trim()

    private fun writeState(name: String, value: String) {
        dir.mkdirs()
        File(dir, name).writeText(value)
    }

    private inner class Slot(private val prefix: String) {
        fun newest(): File? = files().maxByOrNull { versionKey(versionOf(it)) }

        fun versionOf(f: File): String = f.name.removePrefix(prefix).removeSuffix(SUFFIX)

        fun install(version: String, bytes: ByteArray): File {
            dir.mkdirs()
            val dest = File(dir, "$prefix$version$SUFFIX")
            val tmp = File(dir, "$prefix$version$SUFFIX.part")
            tmp.writeBytes(bytes)
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            files().forEach { if (it != dest) it.delete() }
            return dest
        }

        private fun files(): List<File> =
            dir.listFiles { f -> f.isFile && f.name.startsWith(prefix) && f.name.endsWith(SUFFIX) }.orEmpty().toList()
    }

    private companion object {
        const val SUFFIX = ".whl"
        const val WANTED = "rescue-wanted.txt"
        const val PROVEN = "proven-version.txt"
        const val REJECTED = "rejected-version.txt"

        /** Zero-pad each dotted segment so date-based versions sort correctly as strings. */
        fun versionKey(v: String): String =
            v.split(".").joinToString(".") { it.padStart(VERSION_PAD, '0') }

        const val VERSION_PAD = 4
    }
}

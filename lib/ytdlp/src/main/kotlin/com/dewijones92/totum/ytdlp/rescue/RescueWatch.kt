package com.dewijones92.totum.ytdlp.rescue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.ytdlp.ExtractionResult
import com.dewijones92.totum.ytdlp.YtDlpEngine

/** Which extraction errors say the yt-dlp itself is broken, rather than the video or the network. */
public object RescueSignals {

    private val engineFaults = listOf(
        "requested format is not available",
        "challenge solver",
        "unable to extract",
        "nsig extraction failed",
    )

    public fun isEngineFault(detail: String): Boolean = engineFaults.any { detail.contains(it, ignoreCase = true) }
}

/**
 * Counts consecutive engine-fault failures on DISTINCT videos. One video failing says nothing about
 * yt-dlp (it may be removed or restricted); several different ones in a row with no success between
 * is what a broken extractor looks like.
 */
public class RescueTrigger(private val distinctVideosNeeded: Int = DEFAULT_DISTINCT_VIDEOS) {

    private val failed = LinkedHashSet<String>()

    @Synchronized
    public fun succeeded(): Unit = failed.clear()

    /** True exactly when this failure is the one that reaches the threshold. */
    @Synchronized
    public fun failed(videoId: String): Boolean = failed.add(videoId) && failed.size == distinctVideosNeeded

    @Synchronized
    public fun videos(): List<String> = failed.toList()

    public companion object {
        public const val DEFAULT_DISTINCT_VIDEOS: Int = 3
    }
}

/** Where "a rescue is wanted, and why" is remembered: a file on the phone, memory on the Pi and in the CLI. */
public interface RescueLedger {
    public fun rescueWanted(): String?

    /** Records that a rescue is wanted. Returns false when one was already wanted. */
    public fun wantRescue(reason: String): Boolean

    public fun clearRescueWanted()

    /** Withdraws the cached rescue [version] from the next start. Returns true when one was withdrawn. */
    public fun retireRescue(version: String, reason: String): Boolean
}

public class InMemoryRescueLedger : RescueLedger {
    @Volatile
    private var reason: String? = null

    override fun retireRescue(version: String, reason: String): Boolean = false

    override fun rescueWanted(): String? = reason

    @Synchronized
    override fun wantRescue(reason: String): Boolean {
        if (this.reason != null) return false
        this.reason = reason
        return true
    }

    override fun clearRescueWanted() {
        reason = null
    }
}

/**
 * Watches the extractions an app really makes. When the yt-dlp in use ([bundledLabel]) is failing on
 * YouTube it records that a rescue is wanted and calls [onWanted]; when extractions succeed again with
 * no rescue in use, it withdraws the request. One policy for the phone, the Pi's `totum serve` and the CLI.
 */
public class RescueWatch(
    private val ledger: RescueLedger,
    private val bundledLabel: String,
    private val onWanted: () -> Unit,
    private val trigger: RescueTrigger = RescueTrigger(),
) {

    public fun observe(url: HttpUrl, result: ExtractionResult, rescueInUse: String?) {
        when {
            result is ExtractionResult.Success && result.metadata.formats.isNotEmpty() -> succeeded(rescueInUse)
            result is ExtractionResult.Failure.Extractor && RescueSignals.isEngineFault(result.detail) ->
                failed(videoId(url), result.detail, rescueInUse)
        }
    }

    private fun succeeded(rescueInUse: String?) {
        val had = trigger.videos()
        trigger.succeeded()
        if (rescueInUse == null && ledger.rescueWanted() != null) {
            ledger.clearRescueWanted()
            Diag.log(
                "engine",
                "dewidebug rescue withdrawn: $bundledLabel extracted a video again (failures seen before: $had)",
            )
        }
    }

    private fun failed(id: String, detail: String, rescueInUse: String?) {
        val tripped = trigger.failed(id)
        val seen = trigger.videos()
        Diag.log(
            "engine",
            "dewidebug extraction failed like a broken yt-dlp on $id (${seen.size} distinct video(s) in a row: " +
                "$seen; in use=$bundledLabel rescueInUse=${rescueInUse ?: "none"}): ${detail.take(DETAIL_CHARS)}",
        )
        if (!tripped) return
        val reason = "extraction failed on ${seen.size} distinct videos in a row $seen with no success between; " +
            "in use $bundledLabel, rescue in use ${rescueInUse ?: "none"}; " +
            "last: ${detail.take(DETAIL_CHARS)}"
        if (rescueInUse != null) retire(rescueInUse, seen, reason)
        val isNew = ledger.wantRescue(reason)
        Diag.warn(
            "engine",
            "dewidebug rescue wanted (${if (isNew) "new request" else "already requested"}): $reason",
        )
        onWanted()
    }

    private fun retire(rescue: String, seen: List<String>, reason: String) {
        val withdrawn = ledger.retireRescue(rescue, reason)
        Diag.warn(
            "engine",
            "dewidebug rescue yt-dlp $rescue is failing on YouTube too [${seen.size} distinct video(s) in a row: " +
                "$seen; bundled=$bundledLabel withdrawn=$withdrawn]: " +
                if (withdrawn) {
                    "it is rejected, the next start runs the bundled yt-dlp, and a newer rescue may be fetched"
                } else {
                    "nothing cached to withdraw (this engine has no wheel cache)"
                },
        )
    }

    private fun videoId(url: HttpUrl): String =
        Regex("""[?&]v=([\w-]{11})""").find(url.value)?.groupValues?.get(1) ?: url.value

    private companion object {
        const val DETAIL_CHARS = 200
    }
}

/** Feeds every extraction an engine makes to a [RescueWatch], so every adapter (phone, Pi, CLI) is watched alike. */
public class RescueWatchingEngine(
    private val delegate: YtDlpEngine,
    private val watch: RescueWatch,
    private val rescueInUse: () -> String? = { null },
) : YtDlpEngine by delegate {

    override suspend fun extract(url: HttpUrl): ExtractionResult =
        delegate.extract(url).also { watch.observe(url, it, rescueInUse()) }

    public companion object {
        /**
         * For an engine that runs the machine's own yt-dlp (the Pi's `totum serve` and the CLI): there is
         * no cache of wheels to swap, so a wanted rescue is a logged instruction to upgrade it.
         */
        public fun forSystemYtDlp(engine: YtDlpEngine): RescueWatchingEngine {
            val watch = RescueWatch(
                ledger = InMemoryRescueLedger(),
                bundledLabel = "the system yt-dlp",
                onWanted = {
                    Diag.warn(
                        "engine",
                        "dewidebug the system yt-dlp is failing on YouTube; upgrade it: " +
                            "python3 -m pip install --user -U 'yt-dlp[default]'",
                    )
                },
            )
            return RescueWatchingEngine(engine, watch)
        }
    }
}

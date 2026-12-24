package com.dewijones92.totum.data.pictures

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.formatBytes
import java.util.EnumMap

internal class PictureTally(private val limits: PictureLimits, private val now: () -> Long) {

    private var fetched = 0
    private var fetchedBytes = 0L
    private var fetchedOnMobileData = 0
    private var copied = 0
    private var removed = 0
    private val failedTries = EnumMap<PictureProblem, Int>(PictureProblem::class.java)

    private var standings: Map<PictureStanding, Int> = emptyMap()
    private var items = 0
    private var usage = PictureUsage(0, 0)
    private var network: PictureNetwork? = null
    private var held: String? = null

    private var saidLine: String? = null
    private var saidAtMs = 0L

    @Synchronized
    fun fetched(bytes: Int, metered: Boolean) {
        fetched++
        fetchedBytes += bytes
        if (metered) fetchedOnMobileData++
    }

    @Synchronized
    fun copied() {
        copied++
    }

    @Synchronized
    fun removed(count: Int) {
        removed += count
    }

    @Synchronized
    fun failed(problem: PictureProblem) {
        failedTries.merge(problem, 1, Int::plus)
    }

    @Synchronized
    fun look(wanted: WantedPictures, network: PictureNetwork, judge: PictureJudge, usage: PictureUsage, held: String?) {
        val counts = EnumMap<PictureStanding, Int>(PictureStanding::class.java)
        wanted.inOrder.forEach { counts.merge(judge.standing(it, network), it.users, Int::plus) }
        if (wanted.withoutLink > 0) counts[PictureStanding.NO_LINK] = wanted.withoutLink
        standings = counts
        items = wanted.items
        this.usage = usage
        this.network = network
        this.held = held
    }

    @Synchronized
    fun sayIfDue(extra: String) {
        val line = line(extra)
        if (line == saidLine) return
        if (saidLine != null && now() - saidAtMs < limits.sayEveryMs) return
        saidLine = line
        saidAtMs = now()
        Diag.log("download", "dewidebug saved pictures: $line")
    }

    @Synchronized
    fun nextSayingAt(extra: String): Long =
        if (saidLine == null || line(extra) == saidLine) PictureFailures.NEVER else saidAtMs + limits.sayEveryMs

    @Synchronized
    fun facts(maxBytes: Long): Map<String, String> = mapOf(
        "pictures.downloadedItems" to "$items item(s) downloaded, ${withPicture()} with a saved picture, ${lacking()}",
        "pictures.saved" to
            "${usage.count} picture(s), ${formatBytes(usage.bytes)} of at most ${formatBytes(maxBytes)}",
        "pictures.sinceStart" to work(),
        "pictures.network" to networkWords(),
    )

    private fun withPicture(): Int = standings[PictureStanding.SAVED] ?: 0

    private fun lacking(): String {
        val why = standings.filterKeys { it != PictureStanding.SAVED }
        if (why.isEmpty()) return "none without"
        return "${why.values.sum()} without: " + why.entries.joinToString { "${it.value} ${it.key.words}" }
    }

    private fun work(): String =
        "$fetched fetched (${formatBytes(fetchedBytes)}, $fetchedOnMobileData on mobile data), " +
            "$copied copied from the picture cache, $removed removed as no longer needed, failed tries: " +
            failedTries.entries.joinToString { "${it.value} ${it.key.label}" }.ifEmpty { "none" }

    private fun networkWords(): String {
        val now = network ?: return "not looked at yet"
        return "online=${now.online} metered=${now.metered} mobileDataAllowed=${now.mobileAllowed}" +
            held?.let { "; waiting because $it" }.orEmpty()
    }

    private fun line(extra: String): String =
        "$items item(s) downloaded, ${withPicture()} with a saved picture, ${lacking()}; " +
            "${usage.count} picture(s) on disk, ${formatBytes(usage.bytes)}; since the app started: ${work()} " +
            "[${networkWords()}]" + extra.takeIf { it.isNotEmpty() }?.let { "; pictures drawn: $it" }.orEmpty()
}

package com.dewijones92.totum.data.pictures

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.youTubeThumbnailFallback
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

public class PictureKeeper(
    private val store: SavedPictures,
    private val source: PictureSource,
    failuresFile: File,
    private val prepared: (ByteArray) -> ByteArray?,
    private val alreadyHeld: suspend (String) -> ByteArray? = { null },
    private val holdOff: () -> String? = { null },
    private val meteredNow: () -> Boolean = { false },
    private val drawn: () -> String = { "" },
    private val limits: PictureLimits = PictureLimits(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class Work(val wanted: WantedPictures, val network: PictureNetwork)

    private enum class Ended { DONE, OVERTAKEN, HELD, TROUBLED }

    private val failures = PictureFailures(failuresFile, now)
    private val judge = PictureJudge(store, failures, limits, now)
    private val tally = PictureTally(limits, now)
    private val settled = MutableStateFlow(false)
    private val unneededPictures = Unneeded<PictureKey>(limits.keepUnneededMs, now)
    private val unneededFailures = Unneeded<String>(limits.keepUnneededMs, now)
    private val lookedInCache = HashSet<String>()
    private var stops = 0

    public suspend fun keepUp(needs: Flow<List<NeededPicture>>, network: Flow<PictureNetwork>): Unit = coroutineScope {
        store.load()
        val latest = combine(
            needs.distinctUntilChanged().map { WantedPictures(it) },
            network.distinctUntilChanged(),
        ) { wanted, link -> Work(wanted, link) }.stateIn(this)
        var before: PictureNetwork? = null
        while (true) {
            val work = latest.value
            if (before != null && before != work.network) networkChanged(before, work.network)
            before = work.network
            val waitMs = pass(work) { latest.value !== work }
            withTimeoutOrNull(waitMs) { latest.first { it !== work } }
        }
    }

    public suspend fun awaitSettled() {
        settled.first { it }
    }

    public fun diagnostics(): Map<String, String> = tally.facts(store.maxBytes)

    private fun networkChanged(before: PictureNetwork, after: PictureNetwork) {
        stops = 0
        val joinedWifi = after.online && !after.metered && (before.metered || !before.online)
        if (joinedWifi) failures.forgetWhatTheNetworkCaused()
    }

    private suspend fun pass(work: Work, overtaken: () -> Boolean): Long {
        settled.value = false
        tidy(work.wanted)
        copyWhatTheCacheHolds(work, overtaken)
        val ended = fetchAll(work, overtaken)
        tally.look(work.wanted, work.network, judge, store.usage.value, held = reasonToWait(work.network))
        tally.sayIfDue(drawn())
        settled.value = ended == Ended.DONE || ended == Ended.TROUBLED
        return waitAfter(ended, work.wanted)
    }

    private fun tidy(wanted: WantedPictures) {
        val oldFailures = unneededFailures.due(failures.links(), wanted.linkHashes)
        if (oldFailures.isNotEmpty()) failures.forgetAll(oldFailures)
        val oldPictures = unneededPictures.due(store.keys(), wanted.keys)
        if (oldPictures.isNotEmpty()) tally.removed(store.remove(oldPictures))
    }

    private suspend fun copyWhatTheCacheHolds(work: Work, overtaken: () -> Boolean) {
        for (wanted in work.wanted.inOrder) {
            if (overtaken()) return
            if (wanted.link.key in store || !lookedInCache.add(wanted.link.linkHash)) continue
            copyFromCache(wanted.link)
        }
    }

    private suspend fun copyFromCache(link: PictureLink): Boolean {
        val bytes = alreadyHeld(link.url)?.let(prepared) ?: return false
        if (!keep(link, bytes)) return false
        tally.copied()
        return true
    }

    private suspend fun fetchAll(work: Work, overtaken: () -> Boolean): Ended {
        val ready = work.wanted.inOrder.filter { judge.standing(it, work.network) == PictureStanding.READY }
        val lanes = if (work.network.metered) limits.lanesOnMobileData else limits.lanes
        var troubles = 0
        for (batch in ready.chunked(lanes)) {
            if (overtaken()) return Ended.OVERTAKEN
            if (reasonToWait(work.network) != null) return Ended.HELD
            val problems = coroutineScope {
                batch.map { wanted -> async { fetch(wanted.link, work.network.metered) } }.awaitAll()
            }
            if (!store.hasRoom) return Ended.DONE
            troubles = if (problems.all { it.isTrouble() }) troubles + problems.size else 0
            if (troubles == 0) stops = 0
            if (troubles >= limits.stopAfterTroubles) {
                stops++
                return Ended.TROUBLED
            }
        }
        return Ended.DONE
    }

    private fun reasonToWait(network: PictureNetwork): String? =
        holdOff() ?: "the phone has just left Wi-Fi".takeIf { network.online && !network.metered && meteredNow() }

    private suspend fun fetch(link: PictureLink, metered: Boolean): PictureProblem? {
        if (copyFromCache(link)) return null
        val most = if (metered) limits.biggestOnMobileDataBytes else limits.biggestBytes
        val first = source.fetch(link.url, most)
        val failed = (first as? PictureAnswer.No)
            ?.takeIf { it.problem == PictureProblem.GONE || it.problem == PictureProblem.REFUSED }
        val fallback = failed?.let { link.url.youTubeThumbnailFallback() }
        val answer = if (fallback != null) {
            Diag.log(
                "download",
                "dewidebug saved pictures: ${link.key.value} returned ${failed.problem}; trying hqdefault fallback",
            )
            source.fetch(fallback, most)
        } else {
            first
        }
        val problem = when (answer) {
            is PictureAnswer.No -> answer.problem
            is PictureAnswer.Got -> {
                tally.fetched(answer.bytes.size, metered)
                val bytes = prepared(answer.bytes)
                when {
                    bytes == null -> PictureProblem.NOT_A_PICTURE
                    keep(link, bytes) -> return null
                    else -> PictureProblem.NOT_WRITTEN
                }
            }
        }
        return noted(link, if (problem == PictureProblem.TOO_BIG && metered) PictureProblem.WAITS_FOR_WIFI else problem)
    }

    private fun noted(link: PictureLink, problem: PictureProblem): PictureProblem {
        failures.note(link, problem)
        tally.failed(problem)
        return problem
    }

    private fun keep(link: PictureLink, bytes: ByteArray): Boolean {
        val saved = store.save(link, bytes)
        if (saved) failures.forget(link)
        return saved
    }

    private fun waitAfter(ended: Ended, wanted: WantedPictures): Long {
        val soonest = when (ended) {
            Ended.OVERTAKEN -> now()
            Ended.HELD -> now() + HELD_MS
            Ended.TROUBLED -> now() + (TROUBLED_MS shl (stops - 1).coerceIn(0, MOST_DOUBLINGS))
            Ended.DONE -> minOf(
                judge.nextTryAt(wanted),
                tally.nextSayingAt(drawn()),
                unneededPictures.nextDueAt ?: PictureFailures.NEVER,
            )
        }
        return (minOf(soonest, now() + IDLE_MS) - now()).coerceAtLeast(SHORTEST_WAIT_MS)
    }

    private companion object {
        const val SHORTEST_WAIT_MS = 1_000L
        const val HELD_MS = 15_000L
        const val TROUBLED_MS = 60_000L
        const val MOST_DOUBLINGS = 5
        const val IDLE_MS = 30 * 60_000L
    }
}

private fun PictureProblem?.isTrouble(): Boolean =
    this == PictureProblem.LINK || this == PictureProblem.REFUSED || this == PictureProblem.NOT_WRITTEN

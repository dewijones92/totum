package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.sponsorblock.SegmentLookup
import com.dewijones92.totum.data.targets.TargetSkipped
import com.dewijones92.totum.data.targets.TargetSkips
import com.dewijones92.totum.data.targets.skipCategoriesAsked
import com.dewijones92.totum.data.targets.toTarget
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SegmentSkip
import com.dewijones92.totum.domain.SegmentSkipDecider
import com.dewijones92.totum.domain.SkipCategory
import com.dewijones92.totum.domain.SkipSegment
import com.dewijones92.totum.domain.inWords
import com.dewijones92.totum.domain.skipTargetFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

internal class DeckSkips(
    private val label: String,
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val lookUp: suspend (PlayableItem, Set<SkipCategory>) -> SegmentLookup,
    private val look: suspend () -> Long?,
) {
    private class Settling(val toMs: Long, val sinceMs: Long)

    private class Run(val itemId: String, val categories: Set<SkipCategory>) {
        val nudge = Channel<Unit>(Channel.CONFLATED)
        val decider = SegmentSkipDecider()

        @Volatile var segments: List<SkipSegment>? = null

        @Volatile var last: TargetSkipped? = null
        var settling: Settling? = null
        var askedEndMs: Long? = null
    }

    @Volatile
    private var run: Run? = null

    @Volatile
    private var asked: List<String>? = null

    fun state(): TargetSkips? {
        val segments = run?.segments.orEmpty().map { it.toTarget() }
        if (asked == null && segments.isEmpty()) return null
        return TargetSkips(asked, segments, run?.last)
    }

    fun saved(): TargetSkips? = asked?.let { TargetSkips(it) }

    fun restore(saved: TargetSkips?) {
        asked = saved?.categories
    }

    fun categoriesAsked(ids: List<String>?) {
        if (ids == null || ids == asked) return
        Diag.log(TAG, "$label: the phone skips [${ids.joinToString()}] (was ${asked ?: "not said, so the default"})")
        asked = ids
    }

    fun begin(item: PlayableItem, live: Boolean) {
        val id = item.item.id.value
        val categories = skipCategoriesAsked(asked)
        val before = run
        if (live || categories.isEmpty()) {
            run = null
            val why = if (live) "it is live" else "every category is off on the phone"
            Diag.log(TAG, "$label: $id: no segments asked for, $why")
            return
        }
        val mine = Run(id, categories)
        mine.segments = before?.takeIf { it.itemId == id && it.categories == categories }?.segments
        run = mine
        scope.launch { follow(mine, item) }
    }

    fun end() {
        run = null
    }

    fun sought(toMs: Long) {
        val now = run ?: return
        now.askedEndMs = null
        now.settling = Settling(toMs, clock())
        now.nudge.trySend(Unit)
    }

    private suspend fun follow(mine: Run, item: PlayableItem) {
        val segments = mine.segments ?: found(mine, item)
        if (run !== mine || segments.isEmpty()) return
        mine.segments = segments
        while (run === mine) {
            val place = runCatching { look() }
                .onFailure {
                    if (it is CancellationException) throw it
                    Diag.warn(TAG, "$label: looking for a segment to skip in ${mine.itemId} failed", it)
                }
                .getOrNull()
            withTimeoutOrNull(waitMs(segments, place)) { mine.nudge.receive() }
        }
    }

    private suspend fun found(mine: Run, item: PlayableItem): List<SkipSegment> =
        when (val answer = lookUp(item, mine.categories)) {
            is SegmentLookup.Answered -> answer.segments.also {
                Diag.log(
                    TAG,
                    "$label: ${mine.itemId}: ${it.size} segment(s) to skip: ${it.inWords()} " +
                        "[asked for ${mine.categories.joinToString { category -> category.id }}, " +
                        "${if (asked == null) "the default, the phone did not say" else "the phone's choice"}]",
                )
            }
            is SegmentLookup.Unavailable -> {
                Diag.warn(TAG, "$label: ${mine.itemId}: segments not known, so none are skipped: ${answer.reason}")
                emptyList()
            }
        }

    private fun waitMs(segments: List<SkipSegment>, placeMs: Long?): Long {
        if (placeMs == null) return UNREADY_MS
        val next = segments.map { it.start.inWholeMilliseconds }.filter { it >= placeMs }.minOrNull()
        val inside = segments.skipTargetFor(placeMs.milliseconds) != null
        return if (inside) NEAR_MS else ((next ?: Long.MAX_VALUE) - placeMs).coerceIn(NEAR_MS, FAR_MS)
    }

    fun judge(itemId: String, placeMs: Long, durationMs: Long?): SegmentSkip {
        val now = run?.takeIf { it.itemId == itemId } ?: return SegmentSkip.None
        val segments = now.segments.orEmpty()
        if (segments.isEmpty() || !settled(now, placeMs)) return SegmentSkip.None
        val endMs = segments.skipTargetFor(placeMs.milliseconds)?.inWholeMilliseconds
        if (endMs == null) now.askedEndMs = null
        if (endMs == null || endMs == now.askedEndMs) return SegmentSkip.None
        val skip = now.decider.decide(segments, placeMs.milliseconds, durationMs, clock())
        when (skip) {
            SegmentSkip.None -> Unit
            is SegmentSkip.GivenUp -> Diag.warn(
                TAG,
                "$label: $itemId: the same skip to ${skip.toMs}ms came up ${skip.repeats} times within " +
                    "${skip.withinMs}ms, at ${placeMs}ms of ${durationMs ?: "unknown"}ms " +
                    "[skips so far=${now.last?.count ?: 0}]; giving up on skipping this item",
            )
            is SegmentSkip.Seek -> asking(now, skip, placeMs, endMs)
        }
        return skip
    }

    private fun asking(now: Run, skip: SegmentSkip.Seek, placeMs: Long, endMs: Long) {
        val at = placeMs.milliseconds
        val category = now.segments.orEmpty().firstOrNull { at >= it.start && at < it.end }?.category?.id
        val count = (now.last?.count ?: 0) + 1
        now.askedEndMs = endMs
        now.settling = Settling(skip.toMs, clock())
        now.last = TargetSkipped(placeMs, skip.toMs, count, category)
        val clamped = skip.clampedFromMs?.let { "; the segment ended at ${it}ms, past the item's end" }.orEmpty()
        Diag.log(
            TAG,
            "$label: ${now.itemId}: skipped ${placeMs}ms -> ${skip.toMs}ms (skip $count of this item, " +
                "SponsorBlock ${category ?: "category unknown"})" +
                (if (skip.endsItem) ", which ends the item" else "") + clamped,
        )
    }

    private fun settled(now: Run, placeMs: Long): Boolean {
        val waiting = now.settling ?: return true
        val waitedMs = clock() - waiting.sinceMs
        val arrived = placeMs in (waiting.toMs - SLACK_MS)..(waiting.toMs + waitedMs + SLACK_MS)
        if (!arrived && waitedMs < SETTLE_MS) return false
        if (!arrived) {
            Diag.warn(
                TAG,
                "$label: ${now.itemId}: ${waitedMs}ms after a seek to ${waiting.toMs}ms the receiver says " +
                    "${placeMs}ms; believing it",
            )
        }
        now.settling = null
        return true
    }

    private companion object {
        const val TAG = "sponsorblock"
        const val NEAR_MS = 500L
        const val UNREADY_MS = 1_000L
        const val FAR_MS = 5_000L
        const val SLACK_MS = 3_000L
        const val SETTLE_MS = 15_000L
    }
}

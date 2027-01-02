package com.dewijones92.totum.longones

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.domain.LongOnesPick
import com.dewijones92.totum.domain.LongOnesRules
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.fillingSilenceFrom
import com.dewijones92.totum.domain.pickLongOnes
import com.dewijones92.totum.domain.pillar
import com.dewijones92.totum.durations.VideoLengths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration

data class LongOnesPool(
    val feed: List<MediaItem>,
    val uploads: List<MediaItem>,
    val episodes: List<MediaItem>,
    val staleChannels: Int = 0,
) {
    val all: List<MediaItem> get() = uploads + feed + episodes

    fun merged(): List<MediaItem> {
        val byId = LinkedHashMap<MediaItemId, MediaItem>()
        for (raw in all) {
            val item = if (raw.duration?.isPositive() == false) raw.copy(duration = null) else raw
            val existing = byId[item.id]
            byId[item.id] = existing?.fillingSilenceFrom(item) ?: item
        }
        return byId.values.toList()
    }
}

data class LongOnesState(
    val items: List<MediaItem>? = null,
    val lengthsWaiting: Int = 0,
    val waitingForWifi: Boolean = false,
    val builtAtMs: Long? = null,
    val staleChannels: Int = 0,
)

sealed interface LongOnesRun {
    data object AlreadyRunning : LongOnesRun

    data class Done(val chosen: Int, val lookedUp: Int, val elapsedMs: Long) : LongOnesRun
}

class LongOnesSources(
    val pool: suspend () -> LongOnesPool,
    val playStates: suspend () -> Map<MediaItemId, PlayState>,
    val withoutNotForMe: (List<MediaItem>) -> List<MediaItem>,
    val liveStream: (MediaItem) -> Boolean,
    val freeLength: suspend (MediaItem) -> Duration?,
    val viewsOf: suspend (MediaItem) -> String? = { null },
)

data class LongOnesLimits(
    val rules: LongOnesRules = LongOnesRules(),
    val lookupBudget: Int = LOOKUP_BUDGET,
    val inFlight: Int = IN_FLIGHT,
)

class LongOnes(
    private val sources: LongOnesSources,
    private val lengths: VideoLengths,
    private val streams: KnownStreams,
    private val unmetered: () -> Boolean,
    private val limits: LongOnesLimits = LongOnesLimits(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val running = Mutex()
    private val knownViews = ConcurrentHashMap<MediaItemId, String>()
    private val _state = MutableStateFlow(LongOnesState())

    val state: StateFlow<LongOnesState> = _state.asStateFlow()

    suspend fun refresh(why: String, lookUp: Boolean = true): LongOnesRun {
        if (!running.tryLock()) {
            Diag.log(TAG, "dewidebug refresh ($why): one is already running; not starting a second")
            return LongOnesRun.AlreadyRunning
        }
        try {
            return build(why, lookUp)
        } finally {
            running.unlock()
        }
    }

    private class Eligible(val items: List<MediaItem>, val played: Int, val notForMe: Int, val live: Int)

    private class Round(
        val eligible: List<MediaItem>,
        val known: HashMap<MediaItemId, Duration>,
        val staleChannels: Int,
    ) {
        var pick = LongOnesPick(emptyList(), emptyList(), 0, 0, 0)
        val tried = mutableSetOf<MediaItemId>()
        val outcomes = Outcomes()
        val streamsFound = mutableSetOf<MediaItemId>()
        var wifi = false

        fun waiting(): Int = pick.unknownLength.count { it.id !in tried }
    }

    private suspend fun build(why: String, lookUp: Boolean): LongOnesRun.Done {
        val started = now()
        val gathered = sources.pool()
        val left = eligible(gathered.merged())
        lengths.keep(
            gathered.feed.filter { it.contentKind.keepsItsLength() }
                .mapNotNull { item -> item.duration?.let { item.id.value to it } }.toMap(),
        )
        val round = Round(left.items, HashMap(), gathered.staleChannels)
        left.items.forEach { item -> lengthOf(item)?.let { round.known[item.id] = it } }
        repick(round)
        publish(round)
        while (lookUp && round.outcomes.asked < limits.lookupBudget && lookUpBatch(why, round)) {
            publish(round)
        }
        if (lookUp) fillMissingViews(why, round)
        publish(round)
        val elapsed = now() - started
        log(why, Facts(gathered, left, round, elapsed))
        return LongOnesRun.Done(round.pick.chosen.size, round.outcomes.asked, elapsed)
    }

    private fun repick(round: Round) {
        val candidates = round.eligible.filter { it.id !in round.streamsFound }
        round.pick = pickLongOnes(candidates, { round.known[it.id] }, limits.rules)
    }

    private suspend fun lookUpBatch(why: String, round: Round): Boolean {
        val room = minOf(limits.inFlight, limits.lookupBudget - round.outcomes.asked)
        val batch = round.pick.unknownLength.filter { it.id !in round.tried }.take(room)
        if (batch.isNotEmpty() && !unmetered()) {
            round.wifi = true
            Diag.log(TAG, "dewidebug refresh ($why): ${round.waiting()} length(s) wait for Wi-Fi")
            return false
        }
        if (batch.isEmpty()) return false
        val answers = withContext(PoliteGate.background()) {
            coroutineScope { batch.map { item -> async { item to lengths.lookUp(item) } }.awaitAll() }
        }
        answers.forEach { (item, looked) ->
            round.tried += item.id
            round.outcomes.note(looked)
            if (looked is VideoLengths.Looked.Known) round.known[item.id] = looked.length
        }
        val found = answers.filter { (_, looked) -> looked.isLiveStream() }.map { it.first.id }
        if (found.isNotEmpty()) {
            round.streamsFound += found
            streams.keep(found.map { it.value }, "length check")
            Diag.log(
                TAG,
                "dewidebug refresh ($why): ${found.size} look-up(s) turned out to be live streams, left out: " +
                    found.joinToString { it.value },
            )
        }
        repick(round)
        return true
    }

    suspend fun noteLiveStreams(ids: Collection<String>, via: String) {
        val added = streams.keep(ids, via)
        if (added > 0) Diag.log(TAG, "dewidebug $via: $added of ${ids.size} listed item(s) were new live streams")
    }

    private fun VideoLengths.Looked.isLiveStream(): Boolean = when (this) {
        is VideoLengths.Looked.Known -> endedStream
        is VideoLengths.Looked.NotNow -> reason == VideoLengths.Reason.LIVE_OR_UPCOMING
    }

    private suspend fun eligible(all: List<MediaItem>): Eligible {
        val played = sources.playStates()
        val unplayed = all.filter { it.id !in played }
        val kept = sources.withoutNotForMe(unplayed)
        streams.keep(kept.filter(sources.liveStream).map { it.id.value }, "the live registry or the item's kind")
        val unlive = kept.filterNot { sources.liveStream(it) || streams.has(it.id.value) }
        return Eligible(unlive, all.size - unplayed.size, unplayed.size - kept.size, kept.size - unlive.size)
    }

    private suspend fun lengthOf(item: MediaItem): Duration? =
        item.duration?.takeIf { it.isPositive() } ?: lengths.cached(item.id.value) ?: sources.freeLength(item)

    private suspend fun fillMissingViews(why: String, round: Round) {
        val missing = round.pick.chosen.filter {
            it.pillar == MediaKind.VIDEO && it.viewsText == null && !knownViews.containsKey(it.id)
        }
        if (missing.isEmpty() || !unmetered()) return
        var learned = 0
        missing.chunked(limits.inFlight).forEach { batch ->
            val found = withContext(PoliteGate.background()) {
                coroutineScope {
                    batch.map { item ->
                        async {
                            val views = runCatching { sources.viewsOf(item) }
                                .onFailure { if (it is CancellationException) throw it }
                                .getOrNull()
                            views?.takeIf { it.isNotBlank() }?.let { item.id to it }
                        }
                    }.awaitAll().filterNotNull()
                }
            }
            found.forEach { (id, views) ->
                knownViews[id] = views
                learned++
            }
        }
        if (learned > 0) {
            Diag.log(
                TAG,
                "dewidebug refresh ($why): learned view counts for $learned of ${missing.size} chosen video(s)",
            )
        }
    }

    private fun publish(round: Round) {
        val shown = round.pick.chosen.map { item ->
            if (item.viewsText == null) knownViews[item.id]?.let { item.copy(viewsText = it) } ?: item else item
        }
        _state.value = LongOnesState(shown, round.waiting(), round.wifi, now(), round.staleChannels)
    }

    private class Outcomes {
        var known = 0
        var live = 0
        var none = 0
        var unknown = 0
        var asked = 0

        fun note(looked: VideoLengths.Looked) {
            when (looked) {
                is VideoLengths.Looked.Known -> if (looked.asked) known++
                is VideoLengths.Looked.NotNow -> if (looked.asked) {
                    when (looked.reason) {
                        VideoLengths.Reason.LIVE_OR_UPCOMING -> live++
                        VideoLengths.Reason.NO_LENGTH -> none++
                        VideoLengths.Reason.UNKNOWN -> unknown++
                    }
                }
            }
            val wasAsked = when (looked) {
                is VideoLengths.Looked.Known -> looked.asked
                is VideoLengths.Looked.NotNow -> looked.asked
            }
            if (wasAsked) asked++
        }
    }

    private class Facts(val gathered: LongOnesPool, val eligible: Eligible, val round: Round, val elapsedMs: Long)

    private fun log(why: String, facts: Facts) {
        val gathered = facts.gathered
        val eligible = facts.eligible
        val round = facts.round
        val outcomes = round.outcomes
        val pick = round.pick
        val line = "refresh ($why): pool=${gathered.all.size} (uploads=${gathered.uploads.size} " +
            "feed=${gathered.feed.size} episodes=${gathered.episodes.size}) " +
            "newestInPool=${gathered.all.mapNotNull { it.publishedAt }.maxOrNull() ?: "none"} " +
            "newestChosen=${pick.chosen.mapNotNull { it.publishedAt }.maxOrNull() ?: "none"} " +
            "channelsNotCheckedInTheLast6h=${gathered.staleChannels} eligible=${eligible.items.size} " +
            "(left out: played=${eligible.played} notForMe=${eligible.notForMe} liveStreams=${eligible.live} " +
            "streamsFoundByLookUp=${round.streamsFound.size}) " +
            "lengthsKnown=${round.known.size} askedYouTube=${outcomes.asked} (known=${outcomes.known} " +
            "liveOrUpcoming=${outcomes.live} none=${outcomes.none} unknown=${outcomes.unknown}) " +
            "chosen=${pick.chosen.size}/${limits.rules.limit} tooShort=${pick.tooShort} " +
            "tooLong=${pick.tooLong} " +
            "heldBackByTheCap=${pick.heldBack} lengthsStillUnknown=${round.waiting()} " +
            "waitingForWifi=${round.wifi} in ${facts.elapsedMs}ms"
        Diag.log(TAG, "dewidebug $line")
        Vitals.set("longones.lastRefresh", "${java.time.Instant.ofEpochMilli(now())} $line")
        Vitals.set("longones.chosen", pick.chosen.joinToString(" | ") { "${it.id.value}@${it.duration}" })
    }

    private fun MediaContentKind.keepsItsLength(): Boolean =
        this == MediaContentKind.STANDARD || this == MediaContentKind.WAS_LIVE
}

private const val TAG = "longones"
private const val LOOKUP_BUDGET = 40
private const val IN_FLIGHT = 4

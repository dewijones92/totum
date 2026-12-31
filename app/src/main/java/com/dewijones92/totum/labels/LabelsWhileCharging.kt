package com.dewijones92.totum.labels

import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.common.youTubeVideoId
import com.dewijones92.totum.data.labels.LabelBook
import com.dewijones92.totum.data.labels.pages.NightTally
import com.dewijones92.totum.data.labels.pages.PagesLimits
import com.dewijones92.totum.data.labels.pages.PagesSources
import com.dewijones92.totum.data.labels.pages.WatchPageReader
import com.dewijones92.totum.data.labels.pages.saidWithoutTheAi
import com.dewijones92.totum.data.labels.voices.VoicesAsker
import com.dewijones92.totum.data.labels.voices.VoicesNote
import com.dewijones92.totum.data.labels.voices.VoicesOutcome
import com.dewijones92.totum.data.labels.voices.VoicesTerms
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.canHaveLabels
import com.dewijones92.totum.domain.isTheOwnersOwn
import com.dewijones92.totum.innertube.related.YouTubeRelated
import com.dewijones92.totum.jobs.JobOutcome
import com.dewijones92.totum.queue.learning
import com.dewijones92.totum.queue.watchFactsOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/** What Android does not look at when it starts the job: it knows the charger, the battery and the Wi-Fi. */
class ChargingRules(
    private val switchedOn: () -> Boolean,
    /** Totum is on the screen or plays something: whatever a person does with it goes first. */
    private val inUse: () -> Boolean,
    val metered: () -> Boolean,
) {
    fun whyNotNow(): String? = when {
        !switchedOn() -> "switched off"
        inUse() -> "somebody uses Totum"
        metered() -> "on mobile data"
        else -> null
    }
}

/** The watch pages, on the background lane of the one gate. */
class WatchPages(
    private val related: YouTubeRelated,
    private val lengthOf: suspend (MediaItem) -> Duration?,
    private val rules: ChargingRules,
    private val refused: suspend () -> Boolean,
    private val onLearned: suspend (MediaItem) -> Unit,
) : PagesSources {
    override fun whyNotNow(): String? = rules.whyNotNow()

    override suspend fun youTubeRefuses(): Boolean = refused()

    override suspend fun page(item: MediaItem): MediaItem? =
        withContext(PoliteGate.background()) { related.watchFactsOf(item.id) }
            ?.let { item.learning(it).copy(description = it.description) }

    override suspend fun length(item: MediaItem): Duration? = lengthOf(item)

    override suspend fun learned(item: MediaItem) = onLearned(item)
}

/** Works out labels of the queue while the phone charges (ADR 343): descriptions, and more transcripts than by day. */
class LabelsWhileCharging(
    private val pages: WatchPageReader,
    private val voices: VoicesAsker,
    private val book: LabelBook,
    private val queue: StateFlow<QueueSnapshot>,
    private val rules: ChargingRules,
    private val work: CoroutineContext = Dispatchers.Default,
) {
    private val notes = pages.notes

    /** One run. What it learned is kept as it goes, so it can be stopped at any moment. */
    suspend fun run(longest: Duration = LONGEST): JobOutcome {
        rules.whyNotNow()?.let { return JobOutcome.Skipped(it) }
        val terms = VoicesTerms(TRANSCRIPTS_A_DAY, rules::whyNotNow, ::count)
        val stopped = withTimeoutOrNull(longest) {
            withContext(work) {
                coroutineScope {
                    launch { voices.round(terms) { queue.value.toAskWhoTalks() } }
                    pages.round(queue.value.toReadPages())
                }
            }
        } ?: "${longest.inWholeMinutes} min are over"
        return JobOutcome.Done("stopped: $stopped; ${summary()}")
    }

    private suspend fun count(note: VoicesNote) {
        if (note.from == null) return
        notes.count {
            val more = if (note.outcome == VoicesOutcome.SEVERAL || note.outcome == VoicesOutcome.ONE) 1 else 0
            it.copy(transcripts = it.transcripts + 1, labelled = it.labelled + more)
        }
    }

    /** For Settings, while they are open. */
    fun progress(): Flow<LabelsProgress> = combine(
        queue,
        notes.book,
        book.known,
        voices.notes.book,
    ) { queued, read, known, asked ->
        val videos = queued.toReadPages().filter { it.canHaveLabels }
        LabelsProgress(
            read = videos.count { read.isRead(it.id) || known.of(it).saidWithoutTheAi },
            of = videos.size,
            left = pages.dueOf(videos, known, read).size,
            refused = voices.notes.isRefusedIn(asked),
            enough = notes.tonightIn(read).asks >= PagesLimits().asksANight,
            metered = rules.metered(),
            lastNight = read.lastNight.takeIf { it.at > 0 },
        )
    }.onStart {
        notes.read()
        voices.readNotes()
    }.flowOn(work)

    /** Numbers only, for a report. */
    fun summary(): String {
        val read = notes.ifRead() ?: return "its notes are not read yet"
        val night = read.lastNight
        val pages = read.notes.values.mapNotNull { it.page?.outcome }.groupingBy { it }.eachCount()
        val lengths = read.notes.values.mapNotNull { it.length?.outcome }.groupingBy { it }.eachCount()
        return "watch pages noted $pages, lengths $lengths; " +
            "last night ${night.night} at ${night.at}: ${night.asks} of ${PagesLimits().asksANight} asked, " +
            "${night.descriptions} description(s), ${night.transcripts} transcript(s), ${night.labelled} new label(s)"
    }

    private companion object {
        val LONGEST = 8.minutes
        const val TRANSCRIPTS_A_DAY = 100
    }
}

data class LabelsProgress(
    val read: Int,
    val of: Int,
    /** What can be asked now. A page that failed is not among it until its wait is over. */
    val left: Int = of - read,
    val refused: Boolean = false,
    val enough: Boolean = false,
    val metered: Boolean = false,
    val lastNight: NightTally? = null,
) {
    /** Why no more is read at this moment, the reason that lasts longest first. */
    fun waitsFor(power: Power): LabelsWait = when {
        left == 0 -> LabelsWait.NOTHING
        refused -> LabelsWait.YOUTUBE
        enough -> LabelsWait.TOMORROW
        metered -> LabelsWait.WIFI
        !power.plugged -> LabelsWait.CHARGER
        power.low -> LabelsWait.BATTERY
        else -> LabelsWait.TOTUM_IS_OPEN
    }
}

data class Power(val plugged: Boolean, val low: Boolean)

enum class LabelsWait { NOTHING, YOUTUBE, TOMORROW, WIFI, CHARGER, BATTERY, TOTUM_IS_OPEN }

/** The videos from the place in the queue on, whose watch page has their description. Podcasts bring theirs along. */
internal fun QueueSnapshot.toReadPages(): List<MediaItem> =
    entries.drop(maxOf(place, 0)).map { it.item }.filter { it.hasAWatchPage() }.map { it.item }

private fun PlayableItem.hasAWatchPage(): Boolean = !item.isTheOwnersOwn &&
    item.contentKind != MediaContentKind.LIVE &&
    (handle as? PlayHandle.Video)?.watchUrl?.youTubeVideoId() == item.id.value

package com.dewijones92.totum.data.labels.voices

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.ask.AskOutcome
import com.dewijones92.totum.data.labels.LabelBook
import com.dewijones92.totum.data.sponsorblock.SegmentLookup
import com.dewijones92.totum.data.transcript.TranscriptResult
import com.dewijones92.totum.domain.LabelSource
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.Voices
import com.dewijones92.totum.domain.canHaveLabels
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds

/** All that asking needs from outside. Everything but [ask] and [saved] can be a request to somebody else's server. */
public interface VoicesSources {
    /** Why nothing may be asked now (switched off, no home server, mobile data), or null. */
    public fun whyNotNow(): String?

    /** The words that this phone has already. */
    public suspend fun saved(item: PlayableItem): TranscriptResult.Loaded?

    public suspend fun fetch(item: PlayableItem): TranscriptResult

    /** The adverts, intro and the like in [item], of every kind, also those that are not skipped. */
    public suspend fun sections(item: PlayableItem): SegmentLookup

    public suspend fun ask(request: VoicesRequest): AskOutcome<VoicesAnswer>
}

public data class VoicesLimits(
    val transcriptsADay: Int = 30,
    val piecesADay: Int = 100,
    val betweenMs: Long = 20_000,
)

/** What is different in one round: how many transcripts the day may have by its end, and who listens. */
public class VoicesTerms(
    public val transcriptsADay: Int,
    /** One more reason to stop, looked at before each item. */
    public val whyNotNow: () -> String? = { null },
    public val onNote: suspend (VoicesNote) -> Unit = {},
)

/**
 * Asks the AI at home whether several people talk or one person speaks alone in what comes next in the queue,
 * one item after the other (ADR 343). "Unsure" and every failure reason stay in [VoicesNotes].
 */
public class VoicesAsker(
    public val notes: VoicesNotes,
    private val book: LabelBook,
    private val sources: VoicesSources,
    private val limits: VoicesLimits = VoicesLimits(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val running = Mutex()

    @Volatile
    private var restUntil = 0L

    /** Pieces the home server did not answer for, so that asking again fetches no captions again. Never on disk. */
    private val unanswered = HashMap<MediaItemId, Piece>()

    private class Piece(val text: String, val from: WordsFrom)

    private sealed interface Step {
        data class Noted(val note: VoicesNote) : Step

        /** Nothing was asked of anybody, so the next one need not wait. */
        data object Passed : Step

        data class Stop(val why: String) : Step
    }

    /** Reads what was asked before. A round does so as well, but the item page wants to know it earlier. */
    public suspend fun readNotes(): Unit = notes.read()

    /** Whether nothing stands in the way from outside. A round looks at it again before each item. */
    public fun mayAsk(): Boolean = sources.whyNotNow() == null

    /** How long the home server is left alone, because it gave no answer. */
    public fun restsFor(): Duration = (restUntil - now()).coerceAtLeast(0).milliseconds

    /**
     * Goes through what [queued] says, the nearest first, until all are known or the day is used up. It is read again
     * after each wait, because a round can last ten minutes and the queue can be another one by then.
     */
    public suspend fun round(
        terms: VoicesTerms = VoicesTerms(limits.transcriptsADay),
        queued: () -> List<PlayableItem>,
    ) {
        if (!running.tryLock()) return
        try {
            goThrough(terms, queued)
        } finally {
            running.unlock()
        }
    }

    private suspend fun goThrough(terms: VoicesTerms, queued: () -> List<PlayableItem>) {
        val began = now()
        val ended = LinkedHashMap<String, Int>()
        val tried = HashSet<MediaItemId>()
        var stopped = "all were looked at"
        var due = dueOf(queued(), tried)
        if (due.isEmpty()) return
        while (due.isNotEmpty()) {
            val item = due.first()
            val step = (whyRest() ?: terms.whyNotNow())?.let(Step::Stop) ?: step(item, terms)
            if (step is Step.Stop) {
                stopped = step.why
                break
            }
            tried += item.item.id
            due = if (step is Step.Noted) {
                ended.merge(step.note.told, 1, Int::plus)
                terms.onNote(step.note)
                delay(limits.betweenMs)
                dueOf(queued(), tried)
            } else {
                due.drop(1)
            }
        }
        val today = notes.today()
        Diag.log(
            TAG,
            "dewidebug labels: asked who talks in ${ended.values.sum()} of ${tried.size + due.size} item(s) not " +
                "known yet, in ${now() - began}ms: $ended; stopped: $stopped; today ${today.transcripts} of " +
                "${terms.transcriptsADay} transcript(s), ${today.pieces} of ${limits.piecesADay} piece(s)",
        )
    }

    /** The nearest first. A piece without an answer twice goes behind the others: the server may be well. */
    private suspend fun dueOf(items: List<PlayableItem>, tried: Set<MediaItemId>): List<PlayableItem> {
        val known = book.knownNow()
        val failed = notes.today().unanswered.filterValues { it.failures >= ENOUGH_FAILURES }
        return items.filter {
            val saidBy = known.of(it.item).voices?.by
            it.item.id !in tried && it.item.canHaveLabels && (saidBy == null || saidBy == LabelSource.AI) &&
                notes.isDue(it.item.id)
        }.sortedBy { failed[it.item.id.value]?.failures ?: 0 }
    }

    private suspend fun whyRest(): String? = when {
        now() < restUntil -> "resting after a refusal"
        notes.today().pieces >= limits.piecesADay -> "enough asked for today"
        notes.restsFromYouTube() -> "YouTube said to slow down in the last day"
        else -> sources.whyNotNow()
    }

    private suspend fun step(item: PlayableItem, terms: VoicesTerms): Step {
        unanswered[item.item.id]?.let { return ask(item, it) }
        val saved = sources.saved(item)
        if (saved == null && notes.today().transcripts >= terms.transcriptsADay) return Step.Passed
        val sections = when (val looked = sources.sections(item)) {
            is SegmentLookup.Answered -> looked.segments
            is SegmentLookup.Unavailable -> return noted(item, VoicesOutcome.SECTIONS_NOT_FETCHED)
        }
        val words = saved ?: when (val fetched = fetched(item)) {
            is TranscriptResult.Loaded -> fetched
            is TranscriptResult.None -> return noted(item, item.withoutWords(now()))
            is TranscriptResult.Failed -> return noted(item, VoicesOutcome.TRANSCRIPT_NOT_FETCHED)
        }
        val from = item.wordsFrom(words)
        return when (val piece = PieceOfTalk.of(words.cues, sections)) {
            is PieceOfTalk.Words -> ask(item, Piece(piece.text, from))
            is PieceOfTalk.Nothing -> noted(item, piece.why, from)
        }
    }

    private suspend fun fetched(item: PlayableItem): TranscriptResult {
        notes.countTranscript()
        return sources.fetch(item)
    }

    private suspend fun ask(item: PlayableItem, piece: Piece): Step {
        notes.countPiece()
        unanswered[item.item.id] = piece
        return when (val answered = sources.ask(VoicesRequest(piece.text))) {
            is AskOutcome.Failed -> {
                val givesUp = UNKNOWN_TASK !in answered.reason && notes.failed(item.item.id)
                if (!givesUp) return stopAfter(answered)
                unanswered.remove(item.item.id)
                noted(item, VoicesOutcome.NO_ANSWER, piece.from)
            }
            is AskOutcome.Answered -> {
                unanswered.remove(item.item.id)
                val voices = when (answered.value.says) {
                    VoicesSaid.SEVERAL -> Voices.SEVERAL
                    VoicesSaid.ONE -> Voices.ONE
                    VoicesSaid.UNSURE -> null
                }
                book.saidByTheAi(item.item.id, voices)
                val outcome = when (answered.value.says) {
                    VoicesSaid.SEVERAL -> VoicesOutcome.SEVERAL
                    VoicesSaid.ONE -> VoicesOutcome.ONE
                    VoicesSaid.UNSURE -> VoicesOutcome.NOT_SAID
                }
                noted(item, outcome, piece.from, answered.value.version)
            }
        }
    }

    /** A home server from before this question is no fault, and it is asked again the next day. */
    private fun stopAfter(failed: AskOutcome.Failed): Step {
        val tooOld = UNKNOWN_TASK in failed.reason
        restUntil = now() + (if (tooOld) 1.days else REST).inWholeMilliseconds
        val why = "no answer (${failed.forTheLog})"
        return Step.Stop(if (tooOld) "the home server does not know this question yet" else why)
    }

    private suspend fun noted(
        item: PlayableItem,
        outcome: VoicesOutcome,
        from: WordsFrom? = null,
        version: Int = VoicesQuestion.VERSION,
    ): Step = Step.Noted(notes.note(item.item.id, outcome, version, from))

    /** Numbers only, for a report: how it ended by whose words were read, and how often a hand said otherwise. */
    public fun summary(): String {
        val today = notes.ifRead() ?: return "its notes are not read yet"
        val by = today.notes.entries.groupBy { it.value.told }.map { (told, notes) ->
            val corrected = notes.count { isCorrected(MediaItemId(it.key), it.value) }
            "${notes.size} $told" + if (corrected > 0) " [$corrected corrected by hand]" else ""
        }
        return "${today.notes.size} asked: ${by.joinToString()}; " +
            "today ${today.transcripts} transcript(s) and ${today.pieces} piece(s); " +
            (if (today.refusedAt > 0) "YouTube refused at ${Instant.ofEpochMilli(today.refusedAt)}; " else "") +
            (sources.whyNotNow()?.let { "not now: $it" } ?: "may ask")
    }

    private fun isCorrected(id: MediaItemId, note: VoicesNote): Boolean {
        val byHand = book.known.value.ofItems[id]?.byHand?.voices ?: return false
        return (note.outcome == VoicesOutcome.SEVERAL && byHand == Voices.ONE) ||
            (note.outcome == VoicesOutcome.ONE && byHand == Voices.SEVERAL)
    }

    private companion object {
        const val TAG = "labels"
        val REST = 1.hours
        const val ENOUGH_FAILURES = 2
        const val UNKNOWN_TASK = "no such AI task"
    }
}

private val NEW = 2.days

private fun PlayableItem.withoutWords(now: Long): VoicesOutcome {
    val age = item.publishedAt?.let { (now - it.toEpochMilli()).milliseconds }
    return if (age != null && age < NEW) VoicesOutcome.NO_TRANSCRIPT_YET else VoicesOutcome.NO_TRANSCRIPT
}

private fun PlayableItem.wordsFrom(words: TranscriptResult.Loaded): WordsFrom = when (handle.pillar) {
    MediaKind.PODCAST -> WordsFrom.SHOW
    MediaKind.VIDEO -> if (words.autoGenerated) WordsFrom.AUTO_CAPTIONS else WordsFrom.CAPTIONS
}

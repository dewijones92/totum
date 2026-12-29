package com.dewijones92.totum.data.labels.voices

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.ask.AskOutcome
import com.dewijones92.totum.data.labels.LabelBook
import com.dewijones92.totum.data.sponsorblock.SegmentLookup
import com.dewijones92.totum.data.transcript.TranscriptResult
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.Voices
import com.dewijones92.totum.domain.canHaveLabels
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours

/** All that asking needs from outside. Everything but [ask] and [saved] can be a request to somebody else's server. */
public interface VoicesSources {
    /** Why nothing may be asked now (switched off, no home server, mobile data), or null. */
    public fun whyNotNow(): String?

    /** YouTube says "slow down" or "not a bot": then nothing more is asked that day. */
    public suspend fun youTubeRefuses(): Boolean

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
 * Asks the AI at home whether several people talk in what comes next in the queue, one item after the other (ADR 343).
 * Only "several" is ever shown; everything else stays unsaid, with the reason in [VoicesNotes].
 */
public class VoicesAsker(
    private val notes: VoicesNotes,
    private val book: LabelBook,
    private val sources: VoicesSources,
    private val limits: VoicesLimits = VoicesLimits(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val running = Mutex()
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

    /** Goes through [items], the nearest first, until all are known or the day is used up. */
    public suspend fun round(
        items: List<PlayableItem>,
        terms: VoicesTerms = VoicesTerms(limits.transcriptsADay),
    ) {
        if (!running.tryLock()) return
        try {
            val known = book.knownNow()
            val due = items.filter {
                it.item.canHaveLabels && known.of(it.item).voices == null && notes.isDue(it.item.id)
            }
            if (due.isNotEmpty()) goThrough(due, terms)
        } finally {
            running.unlock()
        }
    }

    private suspend fun goThrough(due: List<PlayableItem>, terms: VoicesTerms) {
        val began = now()
        val ended = LinkedHashMap<String, Int>()
        var stopped = "all were looked at"
        for (item in due) {
            when (val step = (whyRest() ?: terms.whyNotNow())?.let(Step::Stop) ?: step(item, terms)) {
                is Step.Stop -> {
                    stopped = step.why
                    break
                }
                is Step.Noted -> {
                    ended.merge(step.note.told, 1, Int::plus)
                    terms.onNote(step.note)
                    delay(limits.betweenMs)
                }
                Step.Passed -> Unit
            }
        }
        val today = notes.today()
        Diag.log(
            TAG,
            "dewidebug labels: asked who talks in ${ended.values.sum()} of ${due.size} item(s) not known yet, in " +
                "${now() - began}ms: $ended; stopped: $stopped; today ${today.transcripts} of " +
                "${terms.transcriptsADay} transcript(s), ${today.pieces} of ${limits.piecesADay} piece(s)",
        )
    }

    private suspend fun whyRest(): String? = when {
        now() < restUntil -> "resting after a refusal"
        notes.today().pieces >= limits.piecesADay -> "enough asked for today"
        sources.youTubeRefuses() -> {
            restUntil = now() + 1.days.inWholeMilliseconds
            "YouTube says to slow down"
        }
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
            is TranscriptResult.None -> return noted(item, VoicesOutcome.NO_TRANSCRIPT)
            is TranscriptResult.Failed -> return noted(item, VoicesOutcome.TRANSCRIPT_NOT_FETCHED)
        }
        val from = item.wordsFrom(words)
        return when (val piece = PieceOfTalk.of(words.cues, sections)) {
            is PieceOfTalk.Words -> ask(item, Piece(piece.text, from))
            is PieceOfTalk.Nothing -> noted(item, piece.why, from)
        }
    }

    private fun PlayableItem.wordsFrom(words: TranscriptResult.Loaded): WordsFrom = when (handle.pillar) {
        MediaKind.PODCAST -> WordsFrom.SHOW
        MediaKind.VIDEO -> if (words.autoGenerated) WordsFrom.AUTO_CAPTIONS else WordsFrom.CAPTIONS
    }

    private suspend fun fetched(item: PlayableItem): TranscriptResult {
        notes.countTranscript()
        return sources.fetch(item)
    }

    private suspend fun ask(item: PlayableItem, piece: Piece): Step {
        notes.countPiece()
        unanswered[item.item.id] = piece
        return when (val answered = sources.ask(VoicesRequest(piece.text))) {
            is AskOutcome.Failed -> stopAfter(answered.reason)
            is AskOutcome.Answered -> {
                unanswered.remove(item.item.id)
                val several = answered.value.says == VoicesSaid.SEVERAL
                book.saidByTheAi(item.item.id, several)
                val outcome = if (several) VoicesOutcome.SEVERAL else VoicesOutcome.NOT_SAID
                noted(item, outcome, piece.from, answered.value.version)
            }
        }
    }

    /** A home server from before this question is no fault, and it is asked again the next day. */
    private fun stopAfter(reason: String): Step {
        val tooOld = UNKNOWN_TASK in reason
        restUntil = now() + (if (tooOld) 1.days else REST).inWholeMilliseconds
        return Step.Stop(if (tooOld) "the home server does not know this question yet" else "no answer ($reason)")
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
            (sources.whyNotNow()?.let { "not now: $it" } ?: "may ask")
    }

    private fun isCorrected(id: MediaItemId, note: VoicesNote): Boolean =
        note.outcome == VoicesOutcome.SEVERAL && book.known.value.ofItems[id]?.byHand?.voices == Voices.ONE

    private companion object {
        const val TAG = "labels"
        val REST = 1.hours
        const val UNKNOWN_TASK = "no such AI task"
    }
}

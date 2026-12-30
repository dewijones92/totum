package com.dewijones92.totum.data.labels.pages

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.labels.LabelBook
import com.dewijones92.totum.domain.ItemLabels
import com.dewijones92.totum.domain.KnownLabels
import com.dewijones92.totum.domain.LabelSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.canHaveLabels
import com.dewijones92.totum.domain.isAShortIfShortEnough
import com.dewijones92.totum.domain.labelledMaker
import com.dewijones92.totum.domain.withLength
import kotlinx.coroutines.delay
import kotlin.time.Duration

public interface PagesSources {
    /** Why nothing may be asked now (switched off, somebody uses Totum, mobile data), or null. */
    public fun whyNotNow(): String?

    /** YouTube says "slow down" or "not a bot", now or in the last day. */
    public suspend fun youTubeRefuses(): Boolean

    /**
     * [item] with what its watch page says: its description, and a date and views that it lacked. Null: no answer, or
     * one that says nothing of the video, as when it is gone.
     */
    public suspend fun page(item: MediaItem): MediaItem?

    /** Null: it did not come, now. It is asked again another day. */
    public suspend fun length(item: MediaItem): Duration?

    /** The row knows more now. The description is not in it, a row does not keep that. */
    public suspend fun learned(item: MediaItem)
}

/** A person, the show or its own words say something. The AI hears only who talks, so the page can still add to it. */
public val ItemLabels.saidWithoutTheAi: Boolean
    get() = listOfNotNull(voices?.by, clip?.by).any { it != LabelSource.AI }

public data class PagesLimits(val asksANight: Int = 200, val betweenMs: Long = 20_000)

/**
 * Reads the watch page of what nobody looked up yet, for its description, one after the other while the phone charges
 * (ADR 343). The channel with the most of them comes first: that is where a label is missing on many rows.
 */
public class WatchPageReader(
    public val notes: PagesNotes,
    private val book: LabelBook,
    private val sources: PagesSources,
    private val limits: PagesLimits = PagesLimits(),
) {
    /** Goes through [items], given with the nearest first, and says why it stopped. */
    public suspend fun round(items: List<MediaItem>): String {
        val due = dueOf(items, book.knownNow(), notes.read())
        for (item in due) {
            whyRest()?.let { return it }
            step(item)
            whyRest()?.let { return it }
            delay(limits.betweenMs)
        }
        Diag.log(TAG, "dewidebug labels: every watch page is read, of the ${due.size} that were left")
        return ALL_READ
    }

    /** Those of [items] that have something to ask now. What failed before waits behind all that was never tried. */
    public fun dueOf(items: List<MediaItem>, known: KnownLabels, book: PagesNotebook): List<MediaItem> {
        val due = items.filter { it.canHaveLabels && (needsItsPage(it, known, book) || needsItsLength(it, book)) }
        val (again, fresh) = due.partition { book.notes[it.id.value]?.failed == true }
        return fresh.byChannel() + again.byChannel()
    }

    private fun List<MediaItem>.byChannel(): List<MediaItem> =
        groupBy { it.labelledMaker ?: it.id.value }.values.sortedByDescending { it.size }.flatten()

    private fun needsItsPage(item: MediaItem, known: KnownLabels, book: PagesNotebook): Boolean =
        !known.of(item).saidWithoutTheAi && notes.isDue(book.notes[item.id.value]?.page)

    private fun needsItsLength(item: MediaItem, book: PagesNotebook): Boolean =
        item.isAShortIfShortEnough && notes.isDue(book.notes[item.id.value]?.length)

    private suspend fun whyRest(): String? = when {
        sources.youTubeRefuses() -> "YouTube says to slow down"
        notes.tonight().asks >= limits.asksANight -> "enough asked for this night"
        else -> sources.whyNotNow()
    }

    private class Questions(val page: Boolean, val length: Boolean) {
        val count = listOf(page, length).count { it }
    }

    private suspend fun questionsFor(item: MediaItem, known: KnownLabels): Questions {
        val before = notes.read()
        val left = limits.asksANight - notes.tonight().asks
        val page = needsItsPage(item, known, before)
        return Questions(page, length = needsItsLength(item, before) && left > (if (page) 1 else 0))
    }

    /** Two writes of the notes an item: the questions before they are asked, and how it ended. */
    private suspend fun step(item: MediaItem) {
        val known = book.knownNow()
        val asks = questionsFor(item, known)
        if (asks.count == 0) return
        notes.asking(asks.count)

        val page = if (asks.page) readPage(item) else null
        val read = page?.row ?: item
        val length = if (asks.length && goesOnAfter(page)) askLength(read) else null
        val row = length?.row ?: read
        if (row != item) sources.learned(row)

        val gotALabel = page != null && !known.of(item).saidWithoutTheAi && book.knownNow().of(item).saidWithoutTheAi
        val notAsked = asks.count - listOfNotNull(page, length).size
        notes.ended(item.id, page?.outcome, length?.outcome) {
            it.copy(
                asks = it.asks - notAsked,
                descriptions = it.descriptions + if (page?.outcome == PageOutcome.READ) 1 else 0,
                labelled = it.labelled + if (gotALabel) 1 else 0,
            )
        }
    }

    /** YouTube can have refused the page, and somebody can have opened Totum while it came. */
    private suspend fun goesOnAfter(page: Answer?): Boolean =
        page == null || (!sources.youTubeRefuses() && sources.whyNotNow() == null)

    private class Answer(val outcome: PageOutcome, val row: MediaItem)

    private suspend fun readPage(item: MediaItem): Answer {
        val page = sources.page(item) ?: return Answer(PageOutcome.FAILED, item)
        if (page.description.isNullOrBlank()) return Answer(PageOutcome.NO_WORDS, page)
        book.read(page, "a watch page, while charging")
        return Answer(PageOutcome.READ, page.copy(description = item.description))
    }

    private suspend fun askLength(item: MediaItem): Answer {
        val length = sources.length(item) ?: return Answer(PageOutcome.FAILED, item)
        return Answer(PageOutcome.READ, item.withLength(length))
    }

    public companion object {
        public const val ALL_READ: String = "all were looked at"
        private const val TAG = "labels"
    }
}

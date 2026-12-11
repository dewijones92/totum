package com.dewijones92.totum.domain

/**
 * Where the chapter being played ends, for "stop at the end of this chapter".
 *
 * [boundaryMs] is the next chapter's start, or the item's length for the last chapter ([last]); null
 * when the last chapter's length is not known, because there is then nowhere to stop. [title] is the
 * chapter that is ending, empty for the lead-in before the first chapter.
 */
public data class ChapterEnd(val title: String, val startMs: Long, val boundaryMs: Long?, val last: Boolean) {
    public fun holds(positionMs: Long): Boolean =
        positionMs >= startMs && (boundaryMs == null || positionMs < boundaryMs)
}

public sealed interface ChapterStopVerdict {
    public data class Wait(val end: ChapterEnd) : ChapterStopVerdict
    public data object Fire : ChapterStopVerdict
    public data class Retarget(val end: ChapterEnd) : ChapterStopVerdict
}

public object ChapterBoundaries {

    public fun endOfChapterAt(chapters: List<Chapter>, positionMs: Long, durationMs: Long?): ChapterEnd? {
        if (chapters.isEmpty()) return null
        val sorted = chapters.sortedBy { it.start }
        val index = sorted.indexOfLast { it.start.inWholeMilliseconds <= positionMs }
        if (index < 0) {
            val first = sorted.first()
            return ChapterEnd("", 0, first.start.inWholeMilliseconds, last = false)
        }
        val here = sorted[index]
        val next = sorted.getOrNull(index + 1)
        return if (next != null) {
            ChapterEnd(here.title, here.start.inWholeMilliseconds, next.start.inWholeMilliseconds, last = false)
        } else {
            ChapterEnd(here.title, here.start.inWholeMilliseconds, durationMs?.takeIf { it > 0 }, last = true)
        }
    }

    public fun judge(
        armed: ChapterEnd,
        chapters: List<Chapter>,
        positionMs: Long,
        durationMs: Long?,
        slackMs: Long,
    ): ChapterStopVerdict {
        val boundary = armed.boundaryMs
        return when {
            boundary != null && positionMs >= boundary && positionMs <= boundary + slackMs -> ChapterStopVerdict.Fire
            armed.holds(positionMs) -> ChapterStopVerdict.Wait(armed)
            else -> endOfChapterAt(chapters, positionMs, durationMs)
                ?.let { ChapterStopVerdict.Retarget(it) }
                ?: ChapterStopVerdict.Fire
        }
    }
}

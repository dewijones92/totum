package com.dewijones92.totum.data.labels.voices

import com.dewijones92.totum.domain.KnownLabels
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.canHaveLabels

/**
 * Numbers only, for a report: of [onPhone], whose sound is on this phone, those of which nothing says who talks. It
 * tells whether a model that listens to the sound would have anything to do (ADR 343).
 */
public fun VoicesNotes.soundWithoutASureAnswer(onPhone: List<MediaItem>, known: KnownLabels): String {
    val asked = ifRead()?.notes ?: return "its notes are not read yet"
    val unsaid = onPhone.filter { it.canHaveLabels && known.of(it).voices == null }
    val why = unsaid.groupingBy { whyNoAnswer(asked[it.id.value]?.outcome) }.eachCount()
    return "${unsaid.size} of ${onPhone.size} with their sound here have no sure answer" +
        why.entries.joinToString("") { (reason, count) -> ", $count $reason" }
}

private fun whyNoAnswer(outcome: VoicesOutcome?): String = when (outcome) {
    null -> "not asked"
    VoicesOutcome.NO_TRANSCRIPT, VoicesOutcome.NO_TRANSCRIPT_YET, VoicesOutcome.NOT_ENGLISH -> "no English transcript"
    VoicesOutcome.NOT_SAID, VoicesOutcome.SEVERAL, VoicesOutcome.ONE -> "the AI was not sure"
    VoicesOutcome.TOO_SHORT, VoicesOutcome.NEARLY_ALL_SKIPPED -> "too little to read"
    VoicesOutcome.TRANSCRIPT_NOT_FETCHED, VoicesOutcome.NO_ANSWER, VoicesOutcome.SECTIONS_NOT_FETCHED ->
        "tried again later"
}

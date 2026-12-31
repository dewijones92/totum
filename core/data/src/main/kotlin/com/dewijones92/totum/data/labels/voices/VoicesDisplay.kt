package com.dewijones92.totum.data.labels.voices

import com.dewijones92.totum.domain.ItemLabels
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.Voices
import com.dewijones92.totum.domain.canAskWhoTalks
import com.dewijones92.totum.domain.canHaveLabels

/** What a row or item page displays for who talks (ADR 343). */
public enum class VoicesDisplay {
    CONVERSATION,
    ONE_PERSON,
    WAITING,
    CANNOT_TELL,
}

/**
 * The single rule for how an item's conversation classification is shown on rows and the item page (ADR 343).
 * Returns null when the item cannot carry labels or is quiet (switched off, not signed in, or not eligible).
 */
public fun voicesDisplay(
    item: MediaItem,
    pillar: MediaKind,
    labels: ItemLabels,
    asked: VoicesOutcome?,
    askWhoTalks: Boolean,
): VoicesDisplay? {
    if (!item.canHaveLabels) return null
    return when (labels.voices?.answer) {
        Voices.SEVERAL -> VoicesDisplay.CONVERSATION
        Voices.ONE -> VoicesDisplay.ONE_PERSON
        null -> unlabelledDisplay(item, pillar, asked, askWhoTalks)
    }
}

private fun unlabelledDisplay(
    item: MediaItem,
    pillar: MediaKind,
    asked: VoicesOutcome?,
    askWhoTalks: Boolean,
): VoicesDisplay? {
    val waitingEligible = askWhoTalks && item.canAskWhoTalks(pillar)
    return when (asked) {
        null -> VoicesDisplay.WAITING.takeIf { waitingEligible }
        VoicesOutcome.NO_TRANSCRIPT_YET,
        VoicesOutcome.TRANSCRIPT_NOT_FETCHED,
        VoicesOutcome.NO_ANSWER,
        VoicesOutcome.SECTIONS_NOT_FETCHED,
        -> if (waitingEligible) VoicesDisplay.WAITING else VoicesDisplay.CANNOT_TELL
        VoicesOutcome.NOT_SAID,
        VoicesOutcome.NOT_ENGLISH,
        VoicesOutcome.TOO_SHORT,
        VoicesOutcome.NEARLY_ALL_SKIPPED,
        VoicesOutcome.NO_TRANSCRIPT,
        VoicesOutcome.SEVERAL,
        VoicesOutcome.ONE,
        -> VoicesDisplay.CANNOT_TELL
    }
}

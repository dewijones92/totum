package com.dewijones92.totum.domain

import com.dewijones92.totum.common.isYouTubeShortLink
import com.dewijones92.totum.common.youTubeVideoId
import kotlin.time.Duration.Companion.minutes

/**
 * YouTube marks a short only on its own tiles. Elsewhere a `/shorts/` link always says it. "#shorts" in a title says
 * it only with a length that a short can have: people also write it on long videos. Without a length nothing is
 * guessed, so this is asked again when the length is learned.
 */
public fun MediaItem.asAShortIfItIsOne(): MediaItem =
    if (contentKind == MediaContentKind.STANDARD && isAShort) copy(contentKind = MediaContentKind.SHORT) else this

/** How many say "#shorts" in the title, and what they count as, for a report. No title is in it. */
public fun List<MediaItem>.shortsToldInWords(): String {
    val tagged = filter { SHORTS_TAG in it.title }
    val asShort = tagged.count { it.contentKind == MediaContentKind.SHORT }
    val waiting = tagged.count { it.contentKind == MediaContentKind.STANDARD && it.duration == null }
    return "${tagged.size} titles say #shorts: $asShort count as shorts, $waiting have no length yet"
}

/** Its title says "#shorts" and nothing says how long it is, so only its length can tell. */
public val MediaItem.isAShortIfShortEnough: Boolean
    get() = contentKind == MediaContentKind.STANDARD && wantsALength && SHORTS_TAG in title

private val MediaItem.isAShort: Boolean
    get() {
        val link = mediaUrl ?: return false
        return link.isYouTubeShortLink() ||
            link.youTubeVideoId() != null && SHORTS_TAG in title && duration.let { it != null && it <= LONGEST_SHORT }
    }

private val SHORTS_TAG = Regex("""#shorts(?![\p{L}\p{N}_])""", RegexOption.IGNORE_CASE)
private val LONGEST_SHORT = 3.minutes

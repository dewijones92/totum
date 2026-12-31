package com.dewijones92.totum.domain

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.youTubeVideoId
import com.dewijones92.totum.common.youTubeWatchUrl

/** Who says it, the strongest first. [AI] is the one at home, which read a piece of the transcript. */
public enum class LabelSource { YOU, SHOW, DESCRIPTION, AI }

/** Several are people who talk with each other, not one who quotes or thanks others. */
public enum class Voices { SEVERAL, ONE }

public sealed interface Clip {
    /** Cut from something longer: [fullId] when its maker links to that, [atMs] when the link has a place in it. */
    public data class Of(val fullId: MediaItemId? = null, val atMs: Long? = null) : Clip
    public data object Not : Clip
}

/** What one source says of an item, or of all from one channel. Null is silence, and nothing is guessed for it. */
public data class Said(val voices: Voices? = null, val clip: Clip? = null) {
    val isEmpty: Boolean get() = voices == null && clip == null

    /** These answers, and those of [other] where this one is silent. */
    public fun over(other: Said): Said = Said(voices ?: other.voices, clip ?: other.clip)
}

public data class Told<out T : Any>(val answer: T, val by: LabelSource)

/** What is known of an item besides its kind (ADR 343): for each question the strongest source that answers it. */
public data class ItemLabels(val voices: Told<Voices>? = null, val clip: Told<Clip>? = null) {
    /** These, and where they are silent or weaker, [other]. */
    public fun over(other: ItemLabels): ItemLabels =
        ItemLabels(stronger(voices, other.voices), stronger(clip, other.clip))

    private fun <T : Any> stronger(mine: Told<T>?, other: Told<T>?): Told<T>? =
        if (mine == null || other != null && other.by < mine.by) other else mine

    /** Only what a person set. */
    public val byHand: Said
        get() = Said(
            voices = voices?.takeIf { it.by == LabelSource.YOU }?.answer,
            clip = clip?.takeIf { it.by == LabelSource.YOU }?.answer,
        )

    public val isConversation: Boolean get() = voices?.answer == Voices.SEVERAL
    public val isOnePerson: Boolean get() = voices?.answer == Voices.ONE
    public val isClip: Boolean get() = clip?.answer is Clip.Of

    public companion object {
        public fun of(said: Map<LabelSource, Said>): ItemLabels = said.entries.fold(ItemLabels()) { all, (by, says) ->
            all.over(ItemLabels(says.voices?.let { Told(it, by) }, says.clip?.let { Told(it, by) }))
        }
    }
}

public val MediaItem.canHaveLabels: Boolean
    get() = contentKind != MediaContentKind.MUSIC && contentKind != MediaContentKind.AUDIOBOOK && !isKaraoke

/** Something that is only the owner's own: a torrent, a Jellyfin file, a phone file or karaoke. */
public val MediaItem.isTheOwnersOwn: Boolean
    get() = keptOnTheHomeServer || isOnThisPhone || isKaraoke

/** Whether the AI at home can read a transcript of this item to tell who talks (ADR 343). */
public fun MediaItem.canAskWhoTalks(pillar: MediaKind = this.pillar): Boolean {
    if (!canHaveLabels || isTheOwnersOwn) return false
    if (opensExternally || contentKind == MediaContentKind.LIVE) return false
    return when (pillar) {
        MediaKind.VIDEO ->
            mediaUrl?.youTubeVideoId() != null ||
                HttpUrl.parse(id.value)?.youTubeVideoId() != null ||
                youTubeWatchUrl(id.value) != null
        MediaKind.PODCAST -> statedFeed() != null
    }
}

/** Whether the AI at home can read a transcript of this playable item to tell who talks (ADR 343). */
public fun PlayableItem.canAskWhoTalks(): Boolean {
    if (!item.canHaveLabels || item.isTheOwnersOwn) return false
    if (item.opensExternally || item.contentKind == MediaContentKind.LIVE) return false
    return when (handle.pillar) {
        MediaKind.VIDEO -> (handle as? PlayHandle.Video)?.watchUrl?.youTubeVideoId() != null
        MediaKind.PODCAST -> item.statedFeed() != null
    }
}

/**
 * The channel or show that made it, where the item itself says which. Null for what came in a list of many makers, such
 * as shared links, a torrent or files on the phone: "always for this one" would label all of those.
 */
public val MediaItem.labelledMaker: String?
    get() = if (FollowedSources.nothingToFollow(this) != null) {
        null
    } else {
        sourceUrl?.youTubeChannelId ?: statedFeed()?.let { it.feedUrl.youTubeChannelId ?: it.id.value }
    }

/** The labels of every item and every channel or show that has some. */
public data class KnownLabels(
    val ofItems: Map<MediaItemId, ItemLabels> = emptyMap(),
    val ofSources: Map<String, ItemLabels> = emptyMap(),
) {
    public fun of(item: MediaItem): ItemLabels {
        if (!item.canHaveLabels) return NONE
        val own = ofItems[item.id] ?: NONE
        if (ofSources.isEmpty()) return own
        return item.labelledMaker?.let(ofSources::get)?.let(own::over) ?: own
    }

    private companion object {
        val NONE = ItemLabels()
    }
}

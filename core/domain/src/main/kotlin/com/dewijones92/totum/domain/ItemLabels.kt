package com.dewijones92.totum.domain

/** Who says it, the strongest first. */
public enum class LabelSource { YOU, SHOW, DESCRIPTION }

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
    public val isClip: Boolean get() = clip?.answer is Clip.Of

    public companion object {
        public fun of(said: Map<LabelSource, Said>): ItemLabels = said.entries.fold(ItemLabels()) { all, (by, says) ->
            all.over(ItemLabels(says.voices?.let { Told(it, by) }, says.clip?.let { Told(it, by) }))
        }
    }
}

public val MediaItem.canHaveLabels: Boolean
    get() = contentKind != MediaContentKind.MUSIC && contentKind != MediaContentKind.AUDIOBOOK && !isKaraoke

/** The labels of every item and every channel or show that has some. */
public data class KnownLabels(
    val ofItems: Map<MediaItemId, ItemLabels> = emptyMap(),
    val ofSources: Map<String, ItemLabels> = emptyMap(),
) {
    public fun of(item: MediaItem): ItemLabels {
        if (!item.canHaveLabels) return NONE
        val own = ofItems[item.id] ?: NONE
        return ofSources[item.longOnesSource()]?.let(own::over) ?: own
    }

    private companion object {
        val NONE = ItemLabels()
    }
}

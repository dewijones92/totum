package com.dewijones92.totum.domain

/** The one emoji for a kind of item: the glyph in each `item_kind_*` string and on a download group card. */
public object KindEmoji {

    public const val GROUP_FALLBACK: String = "📚"

    public fun of(kind: MediaContentKind, isVideo: Boolean = true): String = when (kind) {
        MediaContentKind.MUSIC -> "🎵"
        MediaContentKind.LIVE -> "🔴"
        MediaContentKind.WAS_LIVE -> "⏺️"
        MediaContentKind.SHORT -> "📱"
        MediaContentKind.AUDIOBOOK -> "🎧"
        MediaContentKind.STANDARD -> if (isVideo) "📺" else "🎙️"
    }

    /** What a group of files holds: its members' kind when they all share one, [GROUP_FALLBACK] otherwise. */
    public fun ofGroup(kinds: Collection<MediaContentKind?>): String {
        val one = kinds.distinct().singleOrNull() ?: return GROUP_FALLBACK
        return of(one)
    }
}

package com.dewijones92.totum.karaoke

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.KaraokeSongId
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import kotlin.time.Duration

/** The same words in Chinese and in English. */
public data class TwoLanguages(public val zh: String, public val en: String) {
    public val both: String get() = if (zh == en) zh else "$zh · $en"
}

public data class KaraokeSong(
    public val id: KaraokeSongId,
    public val title: TwoLanguages,
    public val credit: TwoLanguages,
    public val length: Duration,
    public val picture: HttpUrl,
    public val data: HttpUrl,
) {
    public fun toPlayable(): PlayableItem = PlayableItem(
        MediaItem(
            id = KaraokeIds.id(id),
            sourceId = KaraokeIds.SOURCE,
            title = title.both,
            publishedAt = null,
            duration = length,
            author = credit.both,
            thumbnailUrl = KaraokeIds.picture(id),
            contentKind = MediaContentKind.MUSIC,
        ),
        PlayHandle.Karaoke(id),
    )
}

public enum class Singer { ON, OFF }

public enum class KaraokeFileKind { FILM, SOUND }

/** A finished file at normal speed and in the song's own key; the page's other files are not offered yet. */
public data class KaraokeFile(
    public val kind: KaraokeFileKind,
    public val singer: Singer,
    public val address: HttpUrl,
    public val bytes: Long,
    /** Where in this file the song begins, which is second 0 of its words. */
    public val songStartsAt: Duration = Duration.ZERO,
)

/** What plays: the wanted version, or the one the song has. [canSwitch] when it has both. */
public data class KaraokeChoice(public val file: KaraokeFile, public val canSwitch: Boolean)

public fun List<KaraokeFile>.choose(kind: KaraokeFileKind, singer: Singer): KaraokeChoice? {
    val ofKind = filter { it.kind == kind }
    val file = ofKind.firstOrNull { it.singer == singer } ?: ofKind.firstOrNull() ?: return null
    return KaraokeChoice(file, canSwitch = ofKind.distinctBy { it.singer }.size > 1)
}

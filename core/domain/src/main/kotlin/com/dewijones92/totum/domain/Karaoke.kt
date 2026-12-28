package com.dewijones92.totum.domain

import com.dewijones92.totum.common.HttpUrl

/** A song on the owner's karaoke page. The page promises that it never changes and never means another song. */
@JvmInline
public value class KaraokeSongId private constructor(public val value: String) {
    public companion object {
        private val SHAPE = Regex("[a-z][a-z0-9-]{0,79}")

        public fun parse(raw: String): KaraokeSongId? = raw.takeIf(SHAPE::matches)?.let(::KaraokeSongId)
    }
}

/**
 * How a karaoke song is written down: by its id alone. The addresses on the page change with each release, and the
 * page's own address is private, so neither is ever kept (ADR 305).
 */
public object KaraokeIds {
    public const val SOURCE_NAME: String = "karaoke"
    public const val PREFIX: String = "$SOURCE_NAME:"

    /** Stands for a song's picture in lists, as [PhoneMediaIds.THUMBNAIL_HOST] does for a file's; it leads nowhere. */
    public const val PICTURE_HOST: String = "karaoke.totum.invalid"
    public val SOURCE: SourceId = SourceId(SOURCE_NAME)

    /** What a report, a state dump and Ask read instead of a song's name (ADR 305). */
    public const val UNNAMED: String = "🎤 a karaoke song"
    public const val UNNAMED_ID: String = "${PREFIX}song"

    public fun id(song: KaraokeSongId): MediaItemId = MediaItemId(PREFIX + song.value)

    public fun parse(id: MediaItemId): KaraokeSongId? =
        id.value.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX)?.let(KaraokeSongId::parse)

    public fun isOne(itemId: String): Boolean = itemId.startsWith(PREFIX)

    /** [name] of the item, for the log and what leaves this device: nobody else is told which karaoke song it is. */
    public fun toldName(itemId: String, name: String): String = if (isOne(itemId)) UNNAMED else name

    public fun picture(song: KaraokeSongId): HttpUrl = HttpUrl.of("https://$PICTURE_HOST/${song.value}")

    public fun parsePicture(url: String): KaraokeSongId? =
        url.substringAfter("//$PICTURE_HOST/", missingDelimiterValue = "").let(KaraokeSongId::parse)
}

public val MediaItem.karaokeSong: KaraokeSongId? get() = KaraokeIds.parse(id)

/** The title for a line of the log that has it without quotes or cut short, and for a report. */
public val MediaItem.toldTitle: String get() = KaraokeIds.toldName(id.value, title)

/** Its words are in its picture, so the picture is wanted without being asked for, unlike other music's. */
public val MediaItem.isKaraoke: Boolean get() = karaokeSong != null

/** The song as it may be kept: whatever address it was playing from is gone. */
public fun MediaItem.karaokeOrNull(): PlayableItem? = karaokeSong?.let { song ->
    PlayableItem(
        copy(mediaUrl = null, sourceUrl = null, thumbnailUrl = KaraokeIds.picture(song)),
        PlayHandle.Karaoke(song),
    )
}

/** Whether a tap can start it. A file here and a karaoke song have no address in them. */
public val MediaItem.canStart: Boolean get() = mediaUrl != null || isOnThisPhone || isKaraoke

/** Whether it can be saved on this phone. A file is here already, and a karaoke song cannot be saved yet. */
public val MediaItem.canBeDownloaded: Boolean get() = !isOnThisPhone && !isKaraoke

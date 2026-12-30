package com.dewijones92.totum.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.words.SongWordsFinder
import com.dewijones92.totum.domain.Chapter
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.innertube.music.YouTubeMusicCatalogue
import com.dewijones92.totum.karaoke.Karaoke
import com.dewijones92.totum.playback.SleepTimer
import com.dewijones92.totum.ui.common.LocalItemActions

internal data class PlayerLinks(
    /** The item these belong to, which for a moment is still the one before it; null when nothing is known of it. */
    val itemId: MediaItemId? = null,
    val onArtist: (() -> Unit)? = null,
    val album: String? = null,
    val onAlbum: (() -> Unit)? = null,
    val lyrics: LyricsSource? = null,
    val endOfGroup: EndOfGroupSleep? = null,
    val endOfChapter: EndOfChapterSleep? = null,
)

internal data class EndOfGroupSleep(val title: String, val songs: Int, val start: () -> Unit)

internal data class EndOfChapterSleep(val chapters: Int, val start: () -> Unit)

internal fun endOfChapterSleep(chapters: List<Chapter>, timer: SleepTimer): EndOfChapterSleep? {
    if (chapters.isEmpty()) return null
    return EndOfChapterSleep(chapters.size) { timer.stopAtEndOfChapter() }
}

internal fun endOfGroupSleep(entries: List<QueueEntry>, currentIndex: Int, timer: SleepTimer): EndOfGroupSleep? =
    endOfGroupSleep(entries, currentIndex) { ids, title -> timer.stopAtEndOf(ids, title) }

internal fun endOfGroupSleep(
    entries: List<QueueEntry>,
    currentIndex: Int,
    stopAtEndOf: (List<MediaItemId>, String) -> Unit,
): EndOfGroupSleep? {
    val group = entries.getOrNull(currentIndex)?.group ?: return null
    val rest = entries.drop(currentIndex).takeWhile { it.group?.id == group.id }.map { it.item.item.id }
    if (rest.size < 2) return null
    return EndOfGroupSleep(group.title, rest.size) {
        Diag.log("sleep", "stop at the end of \"${group.title}\": ${rest.size} songs, last ${rest.last().value}")
        stopAtEndOf(rest, group.title)
    }
}

internal val LocalPlayerLinks = compositionLocalOf { PlayerLinks() }

@Composable
internal fun playerLinksFor(
    item: MediaItem?,
    catalogue: YouTubeMusicCatalogue,
    queue: List<QueueEntry>,
    currentIndex: Int,
    timer: SleepTimer,
    chapters: List<Chapter> = emptyList(),
    words: SongWordsFinder? = null,
    karaoke: Karaoke? = null,
): PlayerLinks {
    val actions = LocalItemActions.current
    return remember(item, actions, catalogue, queue, currentIndex, timer, chapters, words, karaoke) {
        val endOfGroup = endOfGroupSleep(queue, currentIndex, timer)
        val endOfChapter = endOfChapterSleep(chapters, timer)
        if (item == null || actions == null) {
            PlayerLinks(endOfGroup = endOfGroup, endOfChapter = endOfChapter)
        } else {
            PlayerLinks(
                itemId = item.id,
                onArtist = actions.sourceLink(item),
                album = item.album?.title,
                onAlbum = actions.albumLink(item),
                lyrics = lyricsFor(item, catalogue, words, karaoke),
                endOfGroup = endOfGroup,
                endOfChapter = endOfChapter,
            )
        }
    }
}

package com.dewijones92.totum.music

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.keepAsideUnreadable
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.data.discover.DiscoverWalk
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.radio.RadioPage
import com.dewijones92.totum.data.radio.RadioSource
import com.dewijones92.totum.data.radio.RadioSources
import com.dewijones92.totum.data.radio.RadioSourcesLines
import com.dewijones92.totum.data.radio.songKey
import com.dewijones92.totum.innertube.music.RadioSeed
import com.dewijones92.totum.queue.aheadIn
import java.io.File

data class RadioTuning(val groupId: String, val title: String, val moods: List<String>, val mood: String?)

internal data class RadioStation(
    val group: QueueGroup,
    val sources: RadioSources,
    val offered: Set<String>,
    val reachedPlayhead: Boolean = false,
    val exhaustedLogged: Boolean = false,
    val walk: DiscoverWalk? = null,
    val seedArtists: Set<String> = emptySet(),
    val ownSongs: Boolean = false,
    val songs: Set<String> = emptySet(),
) {
    val seed: RadioSeed get() = sources.all.seed

    /** The songs it has had, without those still ahead in [queue]: a re-tune takes these out unheard. */
    fun songsHadBy(queue: QueueSnapshot): Set<String> {
        val ahead = queue.aheadIn(group.id)
        val had = queue.entries.filter { it.group?.id == group.id } - ahead.toSet()
        return songs - ahead.queuedSongKeys() + had.queuedSongKeys()
    }

    val tuning: RadioTuning?
        get() = if (walk != null) {
            null
        } else {
            val offeredMoods = sources.moods.map { it.name }
            val mood = sources.mood?.name
            RadioTuning(group.id, group.title, (listOfNotNull(mood) + offeredMoods).distinct(), mood)
        }
}

internal val RadioSeed.isOwnSongsStation: Boolean get() = playlistId.startsWith(ARTIST_SHUFFLE_PREFIX)

internal val RadioSeed.openingSong: String?
    get() = videoId?.takeIf { playlistId == RadioSeed.forSong(it).playlistId }

internal fun List<QueueEntry>.queuedSongKeys(): Set<String> =
    mapNotNullTo(LinkedHashSet()) { songKey(it.item.item.title, it.item.item.author) }

private const val ARTIST_SHUFFLE_PREFIX = "RDAO"

internal class RadioFile(private val file: File?) {

    class Saved(private val lines: List<String>) {
        val group = QueueGroup(line(Line.GROUP_ID), line(Line.GROUP_TITLE))
        val offered = line(Line.OFFERED).split(',').filter { it.isNotEmpty() }.toSet()
        val isDiscover = line(Line.KIND) == DISCOVER_KIND
        val artistId = line(Line.ARTIST_ID)
        val artistName = line(Line.ARTIST_NAME)
        val seedArtists = line(Line.SEED_ARTISTS).split(SEPARATOR).filter { it.isNotEmpty() }.toSet()

        val sources: RadioSources = RadioSourcesLines.read(
            RadioSource(
                RadioSeed(line(Line.VIDEO).ifEmpty { null }, line(Line.PLAYLIST), line(Line.PARAMS).ifEmpty { null }),
                line(Line.CONTINUATION).ifEmpty { null }?.let(RadioPage::Next) ?: RadioPage.Dry,
            ),
            lines.drop(Line.entries.size),
        )

        val ownSongs = lines.getOrNull(Line.entries.size + RadioSourcesLines.COUNT) == OWN_SONGS

        val songs: Set<String>? = lines.getOrNull(Line.entries.size + RadioSourcesLines.COUNT + 1)
            ?.split(SEPARATOR)?.filter { it.isNotEmpty() }?.toSet()

        val unreadableMood: Boolean =
            sources.mood == null && !lines.getOrNull(Line.entries.size + RadioSourcesLines.COUNT - 1).isNullOrEmpty()

        private fun line(at: Line) = lines.getOrNull(at.ordinal).orEmpty()
    }

    fun save(station: RadioStation?) {
        val file = file ?: return
        runCatching {
            if (station == null) file.delete() else file.writeTextReplacing(linesOf(station).joinToString("\n"))
        }.onFailure { Diag.warn("radio", "radio not saved: $it") }
    }

    fun forget() {
        file?.delete()
    }

    fun read(): Saved? {
        val file = file?.takeIf { it.exists() } ?: return null
        val lines = runCatching { file.readLines() }
            .onFailure { Diag.warn("radio", "dewidebug the saved radio cannot be read", it) }
            .getOrDefault(emptyList())
        if (lines.size >= Line.KIND.ordinal) return Saved(lines)
        file.keepAsideUnreadable("radio", "the saved radio is ignored, it has ${lines.size} readable lines")
        return null
    }

    private fun linesOf(station: RadioStation): List<String> = listOf(
        station.seed.videoId.orEmpty(),
        station.seed.playlistId,
        station.seed.params.orEmpty(),
        station.group.id,
        station.group.title,
        station.sources.all.token.orEmpty(),
        station.offered.joinToString(","),
        if (station.walk != null) DISCOVER_KIND else "",
        station.walk?.seed?.id.orEmpty(),
        station.walk?.seed?.name.orEmpty(),
        station.seedArtists.joinToString(SEPARATOR),
    ) + RadioSourcesLines.write(station.sources) +
        listOf(if (station.ownSongs) OWN_SONGS else "", station.songs.joinToString(SEPARATOR))

    private enum class Line {
        VIDEO,
        PLAYLIST,
        PARAMS,
        GROUP_ID,
        GROUP_TITLE,
        CONTINUATION,
        OFFERED,
        KIND,
        ARTIST_ID,
        ARTIST_NAME,
        SEED_ARTISTS,
    }

    private companion object {
        const val DISCOVER_KIND = "discover"
        const val OWN_SONGS = "own-songs"
        const val SEPARATOR = "\u001F"
    }
}

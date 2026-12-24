package com.dewijones92.totum.music

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.discover.DiscoverWalk
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.radio.RadioPage
import com.dewijones92.totum.data.radio.RadioSource
import com.dewijones92.totum.data.radio.RadioSources
import com.dewijones92.totum.data.radio.RadioSourcesLines
import com.dewijones92.totum.innertube.music.RadioSeed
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
) {
    val seed: RadioSeed get() = sources.all.seed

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

private const val ARTIST_SHUFFLE_PREFIX = "RDAO"

internal class RadioFile(private val file: File?) {

    class Saved(private val lines: List<String>) {
        val group = QueueGroup(line(Line.GROUP_ID), line(Line.GROUP_TITLE))
        val offered = line(Line.OFFERED).split(',').filter { it.isNotEmpty() }.toSet()
        val isDiscover = line(Line.KIND) == DISCOVER_KIND
        val artistId = line(Line.ARTIST_ID)
        val artistName = line(Line.ARTIST_NAME)
        val seedArtists = line(Line.SEED_ARTISTS).split(SEED_ARTIST_SEPARATOR).filter { it.isNotEmpty() }.toSet()

        val sources: RadioSources = RadioSourcesLines.read(
            RadioSource(
                RadioSeed(line(Line.VIDEO).ifEmpty { null }, line(Line.PLAYLIST), line(Line.PARAMS).ifEmpty { null }),
                line(Line.CONTINUATION).ifEmpty { null }?.let(RadioPage::Next) ?: RadioPage.Dry,
            ),
            lines.drop(Line.entries.size),
        )

        val ownSongs = lines.getOrNull(Line.entries.size + RadioSourcesLines.COUNT) == OWN_SONGS

        val unreadableMood: Boolean =
            sources.mood == null && !lines.getOrNull(Line.entries.size + RadioSourcesLines.COUNT - 1).isNullOrEmpty()

        private fun line(at: Line) = lines.getOrNull(at.ordinal).orEmpty()
    }

    fun save(station: RadioStation?) {
        val file = file ?: return
        runCatching {
            if (station == null) file.delete() else file.writeText(linesOf(station).joinToString("\n"))
        }.onFailure { Diag.warn("radio", "radio not saved: $it") }
    }

    fun forget() {
        file?.delete()
    }

    fun read(): Saved? {
        val lines = file?.takeIf { it.exists() }?.let { runCatching { it.readLines() }.getOrNull() } ?: return null
        if (lines.size < Line.KIND.ordinal) {
            Diag.warn("radio", "saved radio unreadable (${lines.size} lines); ignoring it")
            return null
        }
        return Saved(lines)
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
        station.seedArtists.joinToString(SEED_ARTIST_SEPARATOR),
    ) + RadioSourcesLines.write(station.sources) + if (station.ownSongs) OWN_SONGS else ""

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
        const val SEED_ARTIST_SEPARATOR = "\u001F"
    }
}

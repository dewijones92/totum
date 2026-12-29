package com.dewijones92.totum.karaoke

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.KaraokeSongId
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Reads the page's two kinds of file. An entry that cannot be read, or that says something this version does not
 * know, is left out; the rest still counts. Only a higher `format` stops the reading.
 */
internal object KaraokeFormat {
    const val KNOWN = 1

    private val json = Json { ignoreUnknownKeys = true }

    fun songs(text: String, from: HttpUrl): KaraokeAnswer<List<KaraokeSong>> =
        read(text, IndexFile.serializer()) { index ->
            index.songs.mapNotNull { entry -> one(entry, SongEntry.serializer())?.toSong(from) }.distinctBy { it.id }
        }

    fun files(text: String, from: HttpUrl): KaraokeAnswer<List<KaraokeFile>> =
        read(text, SongFile.serializer()) { song ->
            song.files.mapNotNull { entry -> one(entry, FileEntry.serializer())?.toFile(from) }
        }

    fun tracks(text: String, from: HttpUrl): KaraokeAnswer<KaraokeTracks> =
        read(text, TracksFile.serializer()) { song ->
            song.tracks.mapNotNull { entry -> one(entry, TrackEntry.serializer()) }
                .filter { it.isOffered && it.type == MP3 && it.content in PARTS }
        }.then { entries ->
            val one = entries.firstOrNull() ?: return@then KaraokeAnswer.No(KaraokeProblem.NO_FILE_FOR_THIS)
            val alike = entries.all { it.samples == one.samples && it.sampleRate == one.sampleRate }
            entries.takeIf { alike }?.map { it.toTrack(from) }
                ?.takeIf { null !in it }?.filterNotNull()?.sideBySide(one.sampleRate, one.samples)
                ?.let { KaraokeAnswer.Ok(it) } ?: KaraokeAnswer.No(KaraokeProblem.NOT_UNDERSTOOD)
        }

    /** The words at the normal speed; none when the song has none that can be read. */
    fun words(text: String): KaraokeAnswer<List<SungLine>> = read(text, WordsFile.serializer()) { song ->
        song.speeds[NORMAL]?.lines.orEmpty()
            .mapNotNull { entry -> one(entry, LineEntry.serializer())?.toLine() }
            .sortedBy { it.startMs }
    }

    private fun <F, T> read(
        text: String,
        shape: DeserializationStrategy<F>,
        take: (F) -> T,
    ): KaraokeAnswer<T> {
        val version = try {
            json.decodeFromString(Versioned.serializer(), text).format
        } catch (_: SerializationException) {
            return KaraokeAnswer.No(KaraokeProblem.NOT_UNDERSTOOD)
        }
        if (version > KNOWN) return KaraokeAnswer.No(KaraokeProblem.NEWER_THAN_THIS_APP)
        return try {
            KaraokeAnswer.Ok(take(json.decodeFromString(shape, text)))
        } catch (_: SerializationException) {
            KaraokeAnswer.No(KaraokeProblem.NOT_UNDERSTOOD)
        }
    }

    private fun <T> one(entry: JsonElement, shape: DeserializationStrategy<T>): T? = try {
        json.decodeFromJsonElement(shape, entry)
    } catch (_: SerializationException) {
        null
    }

    private fun SongEntry.toSong(from: HttpUrl): KaraokeSong? {
        val song = KaraokeSongId.parse(id) ?: return null
        val length = seconds.takeIf { it > 0 && it.isFinite() } ?: return null
        return KaraokeSong(
            id = song,
            title = title.words(),
            credit = credit.words(),
            length = length.seconds,
            picture = from.follow(picture) ?: return null,
            data = from.follow(data) ?: return null,
        )
    }

    private fun Words.words() = TwoLanguages(zh, en)

    private fun FileEntry.toFile(from: HttpUrl): KaraokeFile? {
        if (speed != NORMAL || key != ORIGINAL) return null
        return KaraokeFile(
            kind = KINDS[kind to type] ?: return null,
            singer = SINGERS[content] ?: return null,
            address = from.follow(address) ?: return null,
            bytes = bytes,
            songStartsAt = songStartsAt.takeIf { it > 0 && it.isFinite() }?.seconds ?: Duration.ZERO,
        )
    }

    private val TrackEntry.isOffered: Boolean get() = speed == NORMAL && key == ORIGINAL

    private fun TrackEntry.toTrack(from: HttpUrl): KaraokeTrack? {
        val files = pieces.map { TrackPiece(from.follow(it.address) ?: return null, it.from, it.samples) }
        return KaraokeTrack(PARTS[content] ?: return null, channels, cutAtStart, files)
    }

    private fun LineEntry.toLine(): SungLine? {
        val parts = syllables.map { it.toPart() }
        val inOrder = parts.zipWithNext().all { (one, next) -> one.startMs <= next.startMs }
        val written = parts.isNotEmpty() && parts.all { it.text.isNotEmpty() }
        return if (written && inOrder) SungLine(parts) else null
    }

    private fun SyllableEntry.toPart() = SungPart(
        text = char,
        startMs = start.seconds.inWholeMilliseconds,
        endMs = end.seconds.inWholeMilliseconds,
        reading = pinyin,
        spaceAfter = space,
        pauseBefore = gap,
    )

    private const val NORMAL = "normal"
    private const val ORIGINAL = "original"
    private const val MP3 = "audio/mpeg"
    private val PARTS = mapOf("voice" to SongPart.VOICE, "piano" to SongPart.PIANO, "guide" to SongPart.GUIDE)
    private val KINDS = mapOf(
        ("film" to "video/mp4") to KaraokeFileKind.FILM,
        ("sound" to MP3) to KaraokeFileKind.SOUND,
    )
    private val SINGERS = mapOf("withSinger" to Singer.ON, "withoutSinger" to Singer.OFF)
}

@Serializable
private data class Versioned(val format: Int)

@Serializable
private data class IndexFile(val songs: List<JsonElement>)

@Serializable
private data class Words(val zh: String, val en: String)

@Serializable
private data class SongEntry(
    val id: String,
    val title: Words,
    val credit: Words,
    val seconds: Double,
    val picture: String,
    val data: String,
)

@Serializable
private data class SongFile(val files: List<JsonElement>)

@Serializable
private data class FileEntry(
    val address: String,
    val bytes: Long,
    val type: String,
    val kind: String,
    val content: String,
    val speed: String,
    val key: String,
    val songStartsAt: Double = 0.0,
)

@Serializable
private data class TracksFile(val tracks: List<JsonElement> = emptyList())

@Serializable
private data class TrackEntry(
    val content: String,
    val speed: String,
    val key: String,
    val type: String,
    val samples: Int,
    val sampleRate: Int,
    val channels: Int,
    val cutAtStart: Int,
    val pieces: List<PieceEntry>,
)

@Serializable
private data class PieceEntry(val address: String, val from: Int, val samples: Int)

@Serializable
private data class WordsFile(val speeds: Map<String, SpeedEntry> = emptyMap())

@Serializable
private data class SpeedEntry(val lines: List<JsonElement> = emptyList())

@Serializable
private data class LineEntry(val syllables: List<SyllableEntry>)

@Serializable
private data class SyllableEntry(
    val char: String,
    val start: Double,
    val end: Double,
    val pinyin: String? = null,
    val space: Boolean = false,
    val gap: Boolean = false,
)

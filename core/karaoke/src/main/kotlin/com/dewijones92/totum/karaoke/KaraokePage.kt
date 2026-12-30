package com.dewijones92.totum.karaoke

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.KaraokeSongId
import kotlin.time.Duration

/** One small text file of the page. */
public fun interface KaraokeReader {
    public suspend fun read(address: HttpUrl): KaraokeAnswer<String>
}

/**
 * The owner's karaoke page. Only the address of its index is fixed, so every song's address is read from it again
 * when the song starts: the others change with each release (ADR 305).
 */
public class KaraokePage(private val typedAddress: () -> String, private val reader: KaraokeReader) {

    public suspend fun songs(): KaraokeAnswer<List<KaraokeSong>> {
        val page = KaraokeAddress.parse(typedAddress()) ?: return KaraokeAnswer.No(KaraokeProblem.NO_ADDRESS)
        val index = KaraokeAddress.indexOf(page)
        return reader.read(index).then { KaraokeFormat.songs(it, index) }
    }

    public suspend fun lookUp(
        song: KaraokeSongId,
        kind: KaraokeFileKind,
        singer: Singer,
    ): KaraokeAnswer<KaraokeFound> = about(song) { listed, text ->
        KaraokeFormat.files(text, listed.data).then { files ->
            files.choose(kind, singer)?.let { choice ->
                val startsTogether = choice.file.songStartsAt == Duration.ZERO
                val tracks = KaraokeFormat.tracks(text, listed.data).orNull()?.takeIf { startsTogether }
                KaraokeAnswer.Ok(KaraokeFound(listed, choice, tracks))
            } ?: KaraokeAnswer.No(KaraokeProblem.NO_FILE_FOR_THIS)
        }
    }

    /** The words of [song], timed from where it starts; [KaraokeFile.songStartsAt] says where that is in a file. */
    public suspend fun words(song: KaraokeSongId): KaraokeAnswer<List<SungLine>> =
        about(song) { _, text -> KaraokeFormat.words(text) }

    private suspend fun <T> about(
        song: KaraokeSongId,
        take: (KaraokeSong, String) -> KaraokeAnswer<T>,
    ): KaraokeAnswer<T> = songs().then { songs ->
        val listed = songs.firstOrNull { it.id == song }
            ?: return@then KaraokeAnswer.No(KaraokeProblem.SONG_IS_GONE)
        reader.read(listed.data).then { take(listed, it) }
    }
}

/** [tracks] are the parts of the song one by one, when the page has them and they run alike with the chosen file. */
public data class KaraokeFound(
    public val song: KaraokeSong,
    public val choice: KaraokeChoice,
    public val tracks: KaraokeTracks? = null,
)

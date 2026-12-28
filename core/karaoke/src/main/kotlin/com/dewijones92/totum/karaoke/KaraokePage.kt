package com.dewijones92.totum.karaoke

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.KaraokeSongId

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
            files.choose(kind, singer)?.let { KaraokeAnswer.Ok(KaraokeFound(listed, it)) }
                ?: KaraokeAnswer.No(KaraokeProblem.NO_FILE_FOR_THIS)
        }
    }

    /** The words of [song], with the times they have in its files of [kind]; both versions of a kind run alike. */
    public suspend fun words(song: KaraokeSongId, kind: KaraokeFileKind): KaraokeAnswer<List<SungLine>> =
        about(song) { listed, text ->
            val startsAt = KaraokeFormat.files(text, listed.data).orNull()?.choose(kind, Singer.ON)?.file?.songStartsAt
            val laterMs = startsAt?.inWholeMilliseconds ?: 0
            KaraokeFormat.words(text).then { lines -> KaraokeAnswer.Ok(lines.map { it.later(laterMs) }) }
        }

    private suspend fun <T> about(
        song: KaraokeSongId,
        take: (KaraokeSong, String) -> KaraokeAnswer<T>,
    ): KaraokeAnswer<T> = songs().then { songs ->
        val listed = songs.firstOrNull { it.id == song }
            ?: return@then KaraokeAnswer.No(KaraokeProblem.SONG_IS_GONE)
        reader.read(listed.data).then { take(listed, it) }
    }
}

public data class KaraokeFound(public val song: KaraokeSong, public val choice: KaraokeChoice)

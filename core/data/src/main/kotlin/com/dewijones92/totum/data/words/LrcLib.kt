package com.dewijones92.totum.data.words

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.net.HttpTextFetcher
import com.dewijones92.totum.data.net.OkHttpTextFetcher
import com.dewijones92.totum.data.radio.leadArtist
import com.dewijones92.totum.data.radio.titleForASearch
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.net.URLEncoder
import kotlin.math.roundToLong

public sealed interface WordsAnswer {
    public data class Found(val all: List<SongWords>) : WordsAnswer

    /** [retryAfterS] is what the service asked for, when it said it was asked too often. */
    public data class Failed(val detail: String, val retryAfterS: Long? = null) : WordsAnswer
}

public fun interface WordsSource {
    public suspend fun search(song: SongAsked): WordsAnswer
}

/**
 * lrclib.net, where people share the timed words of songs. Of the song it is told the title and the first artist, and
 * nothing else: it only finds a song that has every name it is given.
 */
public class LrcLib(private val fetcher: HttpTextFetcher) : WordsSource {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun search(song: SongAsked): WordsAnswer {
        val title = titleForASearch(song.title, song.artist).encoded()
        val url = HttpUrl.of("$SEARCH?track_name=$title&artist_name=${leadArtist(song.artist).encoded()}")
        return when (val answer = fetcher.fetch(url)) {
            is FetchResult.Success -> read(answer.body)
            is FetchResult.Failure ->
                if (answer.httpStatus == NOT_FOUND) {
                    WordsAnswer.Found(emptyList())
                } else {
                    WordsAnswer.Failed(answer.detail, answer.retryAfterS)
                }
        }
    }

    private fun read(body: String): WordsAnswer = try {
        WordsAnswer.Found(json.decodeFromString(ListSerializer(Record.serializer()), body).map { it.toWords() })
    } catch (_: SerializationException) {
        WordsAnswer.Failed("the answer could not be read")
    }

    private fun String.encoded(): String = URLEncoder.encode(this, Charsets.UTF_8)

    @Serializable
    private data class Record(
        val id: Long,
        val trackName: String,
        val artistName: String,
        val albumName: String? = null,
        val duration: Double? = null,
        val plainLyrics: String? = null,
        val syncedLyrics: String? = null,
    ) {
        fun toWords(): SongWords {
            val lengthMs = duration?.takeIf { it > 0 }?.let { (it * MS_PER_SECOND).roundToLong() }
            return SongWords(
                id = id,
                title = trackName,
                artist = artistName,
                album = albumName?.takeIf { it.isNotBlank() },
                lengthMs = lengthMs,
                lines = syncedLyrics?.let { Lrc.parse(it, lengthMs) }.orEmpty(),
                plain = plainLyrics?.takeIf { it.isNotBlank() },
            )
        }
    }

    public companion object {
        private const val SEARCH = "https://lrclib.net/api/search"
        private const val NOT_FOUND = 404
        private const val MS_PER_SECOND = 1_000

        /**
         * Asked through [client], with its answers kept in [cache]. LRCLIB requires every client to say its name, its
         * version and where it is from (https://lrclib.net/docs.md). Only these requests say so.
         */
        public fun askedBy(totumVersion: String, client: OkHttpClient, cache: File): LrcLib {
            val whoAsks = "Totum v$totumVersion (https://github.com/dewijones92/totum)"
            return LrcLib(KeptAnswers(OkHttpTextFetcher(client, userAgent = whoAsks), cache))
        }
    }
}

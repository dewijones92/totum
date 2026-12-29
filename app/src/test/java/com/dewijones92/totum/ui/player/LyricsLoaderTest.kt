package com.dewijones92.totum.ui.player

import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.transcript.Cue
import com.dewijones92.totum.data.words.SongAsked
import com.dewijones92.totum.data.words.SongWords
import com.dewijones92.totum.data.words.SongWordsFinder
import com.dewijones92.totum.data.words.WordsAnswer
import com.dewijones92.totum.data.words.WordsShown
import com.dewijones92.totum.data.words.WordsSource
import com.dewijones92.totum.data.words.fake.InMemoryWordsChoices
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.KaraokeSongId
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.music.Lyrics
import com.dewijones92.totum.innertube.music.MusicResult
import com.dewijones92.totum.innertube.music.YouTubeMusicCatalogue
import com.dewijones92.totum.innertube.music.fake.FakeYouTubeMusicCatalogue
import com.dewijones92.totum.karaoke.InMemoryKaraokeChoices
import com.dewijones92.totum.karaoke.Karaoke
import com.dewijones92.totum.karaoke.KaraokeSettings
import com.dewijones92.totum.karaoke.SungLine
import com.dewijones92.totum.karaoke.SungPart
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

class LyricsLoaderTest {

    private val text = Lyrics("Placeholder line one\nPlaceholder line two", "Source: Musixmatch")
    private val asked = mutableListOf<SongAsked>()
    private val failing = object : YouTubeMusicCatalogue by FakeYouTubeMusicCatalogue() {
        override suspend fun lyrics(videoId: String): MusicResult<Lyrics?> = MusicResult.Failure("HTTP 503")
    }

    private fun song(id: String) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("s"),
        title = "Made Up Song",
        publishedAt = null,
        duration = 200.seconds,
        author = "Nobody",
        contentKind = MediaContentKind.MUSIC,
    )

    private fun words(id: Long, seconds: Int, timed: Boolean = true) = SongWords(
        id = id,
        title = "Made Up Song",
        artist = "Nobody",
        album = null,
        lengthMs = seconds * 1_000L,
        lines = if (timed) listOf(Cue(1_000, 2_000, "la")) else emptyList(),
        plain = "la",
    )

    private fun loader(
        id: String,
        catalogue: YouTubeMusicCatalogue = FakeYouTubeMusicCatalogue(),
        source: WordsSource = WordsSource { WordsAnswer.Found(emptyList()) },
    ): LyricsLoader {
        val heard = WordsSource {
            asked += it
            source.search(it)
        }
        return LyricsLoader(song(id), catalogue, SongWordsFinder(heard, InMemoryWordsChoices()))
    }

    @Test
    fun `timed words come before YouTube Music's text, and that is then not asked for`() = runTest {
        val catalogue = FakeYouTubeMusicCatalogue(lyricsById = mapOf(ON_YOUTUBE to text))
        val timed = words(1, 201)

        val state = loader(ON_YOUTUBE, catalogue) { WordsAnswer.Found(listOf(timed)) }.load(lengthMs = null)

        assertEquals(LyricsState.Timed(WordsShown.Shown(timed, 0, emptyList())), state)
        assertEquals(emptyList<String>(), catalogue.lyricsRequests)
        assertEquals("the song's own length is used", listOf(SongAsked("Made Up Song", "Nobody", 200_000)), asked)
    }

    @Test
    fun `the length of what really plays decides, and one that is chosen is remembered`() = runTest {
        val far = words(1, 200)
        val near = words(2, 238)
        val loader = loader(ON_YOUTUBE) { WordsAnswer.Found(listOf(far, near)) }

        assertEquals(LyricsState.Ask(listOf(near)), loader.load(lengthMs = 230_000))
        loader.choose(near, 230_000)
        assertEquals(LyricsState.Timed(WordsShown.Shown(near, 0, listOf(far))), loader.load(230_000))
    }

    @Test
    fun `without timed words YouTube Music's text is shown with its source`() = runTest {
        val catalogue = FakeYouTubeMusicCatalogue(lyricsById = mapOf(ON_YOUTUBE to text))

        val state = loader(ON_YOUTUBE, catalogue) { WordsAnswer.Found(listOf(words(1, 200, timed = false))) }.load(null)

        assertEquals(LyricsState.Shown(text), state)
        assertEquals(listOf(ON_YOUTUBE), catalogue.lyricsRequests)
    }

    @Test
    fun `a song of the phone is looked for by its name, and YouTube is not asked about it`() = runTest {
        val catalogue = FakeYouTubeMusicCatalogue()

        val plain = words(1, 200, timed = false)

        val state = loader(ON_THE_PHONE, catalogue) { WordsAnswer.Found(listOf(plain)) }.load(null)

        assertEquals(LyricsState.Shown(Lyrics("la", source = null)), state)
        assertEquals(emptyList<String>(), catalogue.lyricsRequests)
    }

    @Test
    fun `a song nobody has words for says so`() = runTest {
        assertEquals(LyricsState.None(), loader(ON_YOUTUBE).load(null))
    }

    @Test
    fun `timed words of another length are offered with the text, without it and after a failure`() = runTest {
        val far = words(1, 260)
        val source = WordsSource { WordsAnswer.Found(listOf(far)) }
        val withText = FakeYouTubeMusicCatalogue(lyricsById = mapOf(ON_YOUTUBE to text))

        assertEquals(LyricsState.Shown(text, listOf(far)), loader(ON_YOUTUBE, withText, source).load(null))
        assertEquals(LyricsState.None(listOf(far)), loader(ON_THE_PHONE, source = source).load(null))
        assertEquals(LyricsState.Failed("HTTP 503", listOf(far)), loader(ON_YOUTUBE, failing, source).load(null))
    }

    @Test
    fun `when none of the words fits YouTube Music's text comes, with the others under it`() = runTest {
        val near = words(1, 206)
        val withText = FakeYouTubeMusicCatalogue(lyricsById = mapOf(ON_YOUTUBE to text))
        val loader = loader(ON_YOUTUBE, withText) { WordsAnswer.Found(listOf(near)) }
        assertEquals(LyricsState.Ask(listOf(near)), loader.load(null))

        loader.chooseNone(null)

        assertEquals(LyricsState.Shown(text, listOf(near)), loader.load(null))
    }

    @Test
    fun `a failed look is a failure to retry, not a song without lyrics`() = runTest {
        assertEquals(LyricsState.Failed("HTTP 503"), loader(ON_YOUTUBE, failing).load(null))
        assertEquals(
            LyricsState.Failed("HTTP 429"),
            loader(ON_THE_PHONE) { WordsAnswer.Failed("HTTP 429", retryAfterS = 60) }.load(null),
        )
    }

    @Test
    fun `only the page is asked about a song of the karaoke page, and nobody about anything that is no music`() =
        runTest {
            val catalogue = FakeYouTubeMusicCatalogue()
            val finder = SongWordsFinder({ error("asked") }, InMemoryWordsChoices())
            val madeUp = song(KaraokeIds.id(checkNotNull(KaraokeSongId.parse("tin-boat"))).value)
            val page = Karaoke(
                InMemoryKaraokeChoices(KaraokeSettings(address = "https://songs.example/sing/")),
                { address -> FetchResult.Success(if (address.value.endsWith("index.json")) INDEX else WORDS) },
            )

            val state = lyricsFor(madeUp, catalogue, finder, page)?.load(lengthMs = 9_000)

            val lines = listOf(SungLine(listOf(SungPart("la", 1_000, 2_000))))
            assertEquals(LyricsState.Sung(lines), state)
            assertEquals(lines, state?.toSing(startsAtMs = 0))
            assertEquals("in a film that starts sooner", listOf(3_500L), state?.toSing(2_500)?.map { it.startMs })
            assertEquals(emptyList<String>(), catalogue.lyricsRequests)
            assertNotNull(lyricsFor(song(ON_THE_PHONE), catalogue, finder, page))
            val noMusic = song(ON_YOUTUBE).copy(contentKind = MediaContentKind.STANDARD)
            assertNull(lyricsFor(noMusic, catalogue, finder, page))
        }

    @Test
    fun `words with a time for each line are sung a line at a time, moved as the person moved them`() {
        val shown = WordsShown.Shown(words(1, 200), nudgeMs = 300, others = emptyList())

        assertEquals(listOf(SungLine.allAtOnce("la", 1_300)), LyricsState.Timed(shown).toSing(startsAtMs = 0))
        assertNull(LyricsState.Shown(text).toSing(startsAtMs = 0))
    }

    private companion object {
        const val ON_YOUTUBE = "BNMKGYiJpvg"
        const val ON_THE_PHONE = "phone:audio:7.abc"
        const val INDEX = """{"format":1,"songs":[{"id":"tin-boat","title":{"zh":"錫船","en":"Tin boat"},
            "credit":{"zh":"無名","en":"Nobody"},"seconds":9,"picture":"a.jpg","data":"a.json"}]}"""
        const val WORDS = """{"format":1,"files":[],"speeds":{"normal":{"lines":[
            {"syllables":[{"char":"la","start":1,"end":2}]}]}}}"""
    }
}

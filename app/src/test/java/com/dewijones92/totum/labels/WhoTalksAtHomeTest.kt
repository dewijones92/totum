package com.dewijones92.totum.labels

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.SubtitleFormat
import com.dewijones92.totum.common.SubtitleTrack
import com.dewijones92.totum.data.ask.AskOutcome
import com.dewijones92.totum.data.labels.LabelBook
import com.dewijones92.totum.data.labels.NotebookInMemory
import com.dewijones92.totum.data.labels.fake.InMemoryItemLabelStore
import com.dewijones92.totum.data.labels.voices.VoicesAnswer
import com.dewijones92.totum.data.labels.voices.VoicesAsker
import com.dewijones92.totum.data.labels.voices.VoicesNote
import com.dewijones92.totum.data.labels.voices.VoicesNotebook
import com.dewijones92.totum.data.labels.voices.VoicesNotes
import com.dewijones92.totum.data.labels.voices.VoicesOutcome
import com.dewijones92.totum.data.labels.voices.VoicesRequest
import com.dewijones92.totum.data.labels.voices.VoicesSources
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.net.HttpTextFetcher
import com.dewijones92.totum.data.network.LinkHealth
import com.dewijones92.totum.data.network.LinkQuality
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.sponsorblock.SegmentLookup
import com.dewijones92.totum.data.transcript.Cue
import com.dewijones92.totum.data.transcript.TranscriptLoader
import com.dewijones92.totum.data.transcript.TranscriptResult
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SkipCategory
import com.dewijones92.totum.domain.SkipSegment
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.SourceSkips
import com.dewijones92.totum.domain.showKey
import com.dewijones92.totum.polite.Politeness
import com.dewijones92.totum.settings.InMemoryAppPreferences
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.coroutines.ContinuationInterceptor
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class WhoTalksAtHomeTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val feed = "https://lamps.example.com/feed"
    private val captions = "WEBVTT\n\n00:00:01.000 --> 00:00:04.000\nso what did you do then\n"
    private val prefs = InMemoryAppPreferences().apply {
        setHomeServer("home.example.test", "")
        setHomeServerToken("made-up-token")
    }
    private val asked = mutableListOf<Pair<String, Set<SkipCategory>>>()
    private val fetched = mutableListOf<String>()
    private val tracks = mutableListOf<SubtitleTrack>()
    private var found: SegmentLookup = SegmentLookup.Answered(emptyList())
    private var link = LinkHealth(LinkQuality.GOOD, metered = false)

    private val talk =
        (0 until 100).map { Cue(it * 1_000L, it * 1_000L + 1_000, "and what did you do with the lamp then") }

    private val fetcher = HttpTextFetcher { url ->
        fetched += url.value
        if (url.value == feed) {
            FetchResult.Success(
                """<rss version="2.0" xmlns:podcast="https://podcastindex.org/namespace/1.0"><channel>
                <title>The Lamp Room</title><item><title>Tide tables</title><guid>ep-1</guid>
                <enclosure url="https://lamps.example.com/1.mp3" type="audio/mpeg" length="1"/>
                <podcast:transcript url="https://lamps.example.com/1.vtt" type="text/vtt"/></item></channel></rss>""",
            )
        } else {
            FetchResult.Success(captions)
        }
    }

    private val atHome = WhoTalksAtHome(
        words = SpokenWords(TranscriptLoader(fetcher), { error("no video is looked up here") }, { tracks }),
        settings = { prefs.settings.value },
        sponsorBlock = { id, kinds -> found.also { asked += id to kinds } },
        jobs = { null },
        link = { link },
    )

    private fun video(id: String, kind: MediaContentKind = MediaContentKind.STANDARD) = PlayableItem(
        MediaItem(
            MediaItemId(id),
            SourceId("made-up"),
            "Tide tables",
            publishedAt = null,
            duration = 10.minutes,
            author = "The Lamp Room",
            contentKind = kind,
        ),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=$id")),
    )

    private val episode = PlayableItem(
        MediaItem(
            MediaItemId("ep-1"),
            SourceId(feed),
            "Tide tables",
            publishedAt = null,
            duration = 10.minutes,
        ),
        PlayHandle.Podcast(),
    )

    @Test
    fun `sections of every kind are asked for, and the show's own intro and end count as well`() = runTest {
        val advert = SkipSegment(200.seconds, 230.seconds, SkipCategory.entries.first())
        found = SegmentLookup.Answered(listOf(advert))
        prefs.setSkipCategories(emptySet())
        prefs.setSourceSkips(video("made-up-001").item.showKey()!!, SourceSkips(30_000, 20_000))

        assertEquals(
            SegmentLookup.Answered(
                listOf(advert, SkipSegment(0.seconds, 30.seconds), SkipSegment(580.seconds, 600.seconds)),
            ),
            atHome.sections(video("made-up-001")),
        )
        assertEquals(listOf("made-up-001" to SkipCategory.entries.toSet()), asked)
    }

    @Test
    fun `sections that could not be asked for are not the same as none`() = runTest {
        found = SegmentLookup.Unavailable("no answer")
        prefs.setSourceSkips(video("made-up-001").item.showKey()!!, SourceSkips(30_000, null))
        assertEquals(found, atHome.sections(video("made-up-001")))
    }

    @Test
    fun `an episode's sections are the show's own, and SponsorBlock is not asked`() = runTest {
        prefs.setSourceSkips(episode.item.showKey()!!, SourceSkips(30_000, null))
        assertEquals(
            SegmentLookup.Answered(listOf(SkipSegment(0.seconds, 30.seconds))),
            atHome.sections(episode),
        )
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `an episode's words are its show's own transcript, fetched only when asked for`() = runTest {
        assertNull(atHome.saved(episode))
        assertTrue(fetched.isEmpty())
        val got = atHome.fetch(episode) as TranscriptResult.Loaded
        assertEquals("so what did you do then", got.cues.single().text)
    }

    @Test
    fun `captions saved with a download need no request`() = runTest {
        val file = folder.newFile("made-up-001.vtt").apply { writeText(captions) }
        tracks += SubtitleTrack(
            languageCode = "en",
            label = "English",
            url = HttpUrl.of("https://example.com/made-up.vtt"),
            autoGenerated = false,
            format = SubtitleFormat.VTT,
            savedPath = file.path,
        )
        assertNotNull(atHome.saved(video("made-up-001")))
        assertTrue(fetched.isEmpty())
    }

    @Test
    fun `nothing is asked when it is switched off, on mobile data, offline or without a home server`() {
        assertNull(atHome.whyNotNow())
        assertTrue(prefs.settings.value.willAskWhoTalks)
        link = LinkHealth(LinkQuality.GOOD, metered = true)
        assertEquals("on mobile data", atHome.whyNotNow())
        link = LinkHealth(LinkQuality.NONE, metered = false)
        assertEquals("Wi-Fi without internet", "no connection", atHome.whyNotNow())
        link = LinkHealth(LinkQuality.GOOD, metered = false)
        prefs.setAskWhoTalks(false)
        assertEquals("switched off", atHome.whyNotNow())
        assertFalse(prefs.settings.value.willAskWhoTalks)
        prefs.setAskWhoTalks(true)
        prefs.setHomeServerToken("")
        assertEquals("not signed in to a home server", atHome.whyNotNow())
        assertFalse(prefs.settings.value.willAskWhoTalks)
    }

    @Test
    fun `only what is still to come and can have a transcript is asked about`() {
        val live = video("made-up-003", MediaContentKind.LIVE)
        val song = video("made-up-004", MediaContentKind.MUSIC)
        val noFeed = PlayableItem(
            episode.item.copy(id = MediaItemId("file"), sourceId = SourceId("torrent")),
            PlayHandle.Podcast(),
        )
        val queue = QueueSnapshot(
            listOf(video("made-up-001"), video("made-up-002"), live, song, noFeed, episode).map { QueueEntry(it) },
            currentIndex = 1,
        )
        assertEquals(listOf("made-up-002", "ep-1"), queue.toAskWhoTalks().map { it.item.id.value })
    }

    @Test
    fun `a round runs beside the thread it was started from, and what was asked before is read at once`() = runTest {
        val beside = StandardTestDispatcher(testScheduler, "beside")
        val ranOn = mutableListOf<ContinuationInterceptor?>()
        val sources = object : VoicesSources by atHome {
            override suspend fun saved(item: PlayableItem): TranscriptResult.Loaded {
                ranOn += currentCoroutineContext()[ContinuationInterceptor]
                return TranscriptResult.Loaded(talk, "made up", autoGenerated = false)
            }

            override suspend fun ask(request: VoicesRequest): AskOutcome<VoicesAnswer> {
                ranOn += currentCoroutineContext()[ContinuationInterceptor]
                return AskOutcome.Failed("made up")
            }
        }
        val before = VoicesNotebook(mapOf("made-up-old" to VoicesNote(VoicesOutcome.SEVERAL, version = 1, at = 0)))
        val notes = VoicesNotes(NotebookInMemory(before), io = beside)
        val asker = VoicesAsker(notes, LabelBook(InMemoryItemLabelStore(), backgroundScope), sources)

        val queue = MutableStateFlow(QueueSnapshot(listOf(QueueEntry(episode))))
        asker.followQueue(queue, flowOf(Unit), backgroundScope, beside)
        assertTrue(notes.book.value.notes.isEmpty())
        delay(1.seconds)
        assertEquals(setOf("made-up-old"), notes.book.value.notes.keys)
        assertTrue("the start of the app comes first", ranOn.isEmpty())
        delay(2.minutes)
        assertEquals(listOf(beside, beside), ranOn)
    }

    @Test
    fun `Wi-Fi that comes and goes, a new queue and the switch start one round, and the rest holds`() = runTest {
        val beside = StandardTestDispatcher(testScheduler)
        val now = { 20_000.days.inWholeMilliseconds + testScheduler.currentTime }
        var asks = 0
        val sources = object : VoicesSources by atHome {
            override suspend fun saved(item: PlayableItem) = TranscriptResult.Loaded(talk, "made up", false)

            override suspend fun ask(request: VoicesRequest): AskOutcome<VoicesAnswer> {
                asks++
                delay(3.seconds)
                return AskOutcome.Failed("made up")
            }
        }
        val notes = VoicesNotes(NotebookInMemory(VoicesNotebook()), now, beside)
        val book = LabelBook(InMemoryItemLabelStore(), backgroundScope)
        val queue = MutableStateFlow(QueueSnapshot(listOf(QueueEntry(video("made-up-000")))))
        val looks = MutableStateFlow(0)
        suspend fun allAtOnce() = repeat(10) {
            val good = it % 2 == 1
            link = LinkHealth(if (good) LinkQuality.GOOD else LinkQuality.NONE, metered = !good)
            prefs.setAskWhoTalks(good)
            queue.value = QueueSnapshot((0..it).map { n -> QueueEntry(video("made-up-00$n")) })
            looks.value++
            delay(5.seconds)
        }

        link = LinkHealth(LinkQuality.NONE, metered = true)
        VoicesAsker(notes, book, sources, now = now).followQueue(queue, looks, backgroundScope, beside)
        delay(2.minutes)
        assertEquals("nothing without a connection", 0, asks)
        allAtOnce()
        delay(2.minutes)
        assertEquals("by itself when it can, once", 1, asks)
        allAtOnce()
        delay(50.minutes)
        assertEquals("within the hour", 1, asks)
        delay(15.minutes)
        assertEquals("by itself after the hour", 2, asks)
    }

    @Test
    fun `a refusal of YouTube is noted as it happens, also when it serves again before anybody looks`() = runTest {
        val notes = VoicesNotes(NotebookInMemory(VoicesNotebook()), io = StandardTestDispatcher(testScheduler))
        val polite = Politeness()
        notes.noteRefusals(polite.refusals, backgroundScope, StandardTestDispatcher(testScheduler))
        delay(1.seconds)
        assertFalse(notes.restsFromYouTube())

        polite.botBackOff.refused("made up")
        polite.botBackOff.served("made up")
        delay(1.seconds)
        assertFalse(polite.asksToWait)
        assertTrue(notes.restsFromYouTube())
    }

    @Test
    fun `nothing that is only the owner's own is asked about, also when it seems to come from a feed`() {
        val own = listOf("torrent:abc:1", "jellyfin:9", "karaoke:made-up-song", "phone:audio:42").map {
            episode.copy(item = episode.item.copy(id = MediaItemId(it)))
        }
        val queue = QueueSnapshot((own + episode).map { QueueEntry(it) })
        assertEquals(listOf("ep-1"), queue.toAskWhoTalks().map { it.item.id.value })
    }
}

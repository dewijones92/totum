package com.dewijones92.totum.karaoke

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.data.targets.KaraokePageAsk
import com.dewijones92.totum.diagnostics.reportRedactorFor
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.KaraokeSongId
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.Refusal
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.PlaysOn
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PictureRule
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.QueueNotice
import com.dewijones92.totum.queue.RefusedTap
import com.dewijones92.totum.settings.InMemoryAppPreferences
import com.dewijones92.totum.settings.PlaybackMode
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The real queue, picture rule and lookup against a made-up page, with a stand-in player. */
@OptIn(ExperimentalCoroutinesApi::class)
class KaraokeOnThePhoneTest {

    private inner class Rig(private val test: TestScope) {
        val playback = FakePlaybackController()
        val preferences = InMemoryAppPreferences()
        val choices = InMemoryKaraokeChoices(KaraokeSettings(address = "https://songs.example/sing/"))
        var metered = false
        var release = "r7"
        var songId = "tin-boat"
        var pageAnswers = true
        var status: Int? = null
        var asks = 0
        private var gate: CompletableDeferred<Unit>? = null
        var whileTheDiskIsAsked: () -> Unit = {}
        var nowMs = 1_000_000L
        val karaoke = Karaoke(choices, { address -> answer(address) }, clock = { nowMs })
        val rule = PictureRule({ preferences.settings.value.playbackMode }, { metered }, { playback.playsOn.value })
        val refused = mutableListOf<RefusedTap>()
        val queue = PlaybackQueue(
            playback,
            VideoPlaybackLauncher(
                VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
                playback,
                FakeYouTubeWatchHistory(),
                InMemoryPlayHistoryStore(),
            ),
            test.backgroundScope,
            clock = { nowMs },
            localCopy = {
                whileTheDiskIsAsked()
                null
            },
            pictureRule = rule,
            lookUpKaraoke = karaoke::lookUp,
            playsTheOtherFile = { id -> KaraokeIds.parse(id)?.let(karaoke::hasAnotherFileNow) == true },
        )

        init {
            test.backgroundScope.launch { queue.refusedTaps.collect { refused += it } }
            test.runCurrent()
        }

        private suspend fun answer(address: HttpUrl): FetchResult {
            asks++
            gate?.await()
            return when {
                !pageAnswers -> FetchResult.Failure("no answer", httpStatus = status)
                address.value.endsWith("/songs/index.json") -> FetchResult.Success(madeUpIndex(release, songId))
                else -> FetchResult.Success(MADE_UP_SONG)
            }
        }

        /** Runs [ask] up to where it waits for the page, then [meanwhile], and only then does the page answer. */
        suspend fun <T> whileThePageIsAsked(ask: suspend () -> T, meanwhile: suspend () -> Unit): T {
            val held = CompletableDeferred<Unit>().also { gate = it }
            val before = asks
            val asking = test.async { ask() }
            test.runCurrent()
            assertEquals("the page is not asked yet", before + 1, asks)
            assertFalse("nothing waits for the page", asking.isCompleted)
            meanwhile()
            test.runCurrent()
            gate = null
            held.complete(Unit)
            return asking.await()
        }

        /** Two taps within a moment count as one. */
        suspend fun playLater(song: PlayableItem): Boolean {
            nowMs += 60_000
            return queue.playNow(song)
        }

        suspend fun songs(): List<PlayableItem> = karaoke.songs().orNull().orEmpty().map { it.toPlayable() }

        val plays: String get() = playback.lastItem?.mediaUrl?.value.orEmpty().substringAfter("/songs/")
    }

    private fun rig(body: suspend TestScope.(Rig) -> Unit) = runTest { body(Rig(this)) }

    @Test
    fun `a song opens with its film on the phone, in Listen mode too`() = rig { rig ->
        PlaybackMode.entries.forEach { mode ->
            rig.preferences.setPlaybackMode(mode)
            rig.queue.playNow(rig.songs().first())
            assertEquals("$mode", "r7/media/with.mp4", rig.plays)
        }
    }

    @Test
    fun `on mobile data it is the page's sound, until the picture is asked for`() = rig { rig ->
        rig.metered = true
        val song = rig.songs().first()

        rig.queue.playNow(song)
        assertEquals("r7/media/with.mp3", rig.plays)

        rig.queue.wantsThePictureAgain(song.item.id)
        rig.queue.switchCurrentMode(song.item.id)
        assertEquals("r7/media/with.mp4", rig.plays)
    }

    @Test
    fun `Listen counts for the song that plays and leaves the phone's mode alone`() = rig { rig ->
        rig.preferences.setPlaybackMode(PlaybackMode.VIDEO)
        val song = rig.songs().first()
        rig.queue.playNow(song)

        rig.rule.choose(listen = true, rig.preferences, song.item)
        rig.queue.switchCurrentMode(song.item.id)
        assertEquals("r7/media/with.mp3", rig.plays)
        assertEquals(PlaybackMode.VIDEO, rig.preferences.settings.value.playbackMode)

        rig.rule.choose(listen = false, rig.preferences, song.item)
        rig.queue.switchCurrentMode(song.item.id)
        assertEquals("r7/media/with.mp4", rig.plays)
    }

    @Test
    fun `a speaker gets the sound and a TV the film`() = rig { rig ->
        val song = rig.songs().first()
        rig.playback.playsOnFlow.value = PlaysOn("Kitchen", showsPictures = false)
        rig.queue.playNow(song)
        assertEquals("r7/media/with.mp3", rig.plays)

        rig.playback.playsOnFlow.value = PlaysOn("Living room", showsPictures = true)
        rig.playLater(song)
        assertEquals("r7/media/with.mp4", rig.plays)
    }

    @Test
    fun `the words start where the song starts in the file that was given out, on a TV and after a switch too`() =
        rig { rig ->
            val song = rig.songs().first()
            suspend fun startsAt() = rig.karaoke.startsAtMs(tinBoat).first()
            assertEquals("nothing was given out", 0L, startsAt())

            rig.playback.playsOnFlow.value = PlaysOn("Living room", showsPictures = true)
            rig.queue.playNow(song)
            assertEquals("r7/media/with.mp4" to 2_500L, rig.plays to startsAt())

            rig.playback.playsOnFlow.value = PlaysOn("Kitchen", showsPictures = false)
            rig.queue.switchCurrentMode(song.item.id)
            assertEquals("r7/media/with.mp3" to 0L, rig.plays to startsAt())

            rig.playback.playsOnFlow.value = PlaysOn("Living room", showsPictures = true)
            rig.queue.switchCurrentMode(song.item.id)
            assertEquals("r7/media/with.mp4" to 2_500L, rig.plays to startsAt())
        }

    @Test
    fun `the singer is switched off for the same entry of the queue`() = rig { rig ->
        val song = rig.songs().first()
        rig.queue.playNow(song)
        assertEquals(setOf(tinBoat), rig.karaoke.withBothVersions.value)

        rig.karaoke.setSinger(Singer.OFF)
        rig.queue.switchCurrentMode(song.item.id)

        assertEquals("r7/media/without.mp4", rig.plays)
        assertEquals(1, rig.queue.state.value.entries.size)
    }

    @Test
    fun `a switch that the page does not answer leaves the song playing as it was`() = rig { rig ->
        val song = rig.songs().first()
        rig.queue.playNow(song)
        rig.karaoke.setSinger(Singer.OFF)
        rig.pageAnswers = false
        val before = rig.playback.state.value to rig.playback.played.toList()

        assertFalse(rig.queue.switchCurrentMode(song.item.id))
        runCurrent()

        assertEquals(before, rig.playback.state.value to rig.playback.played.toList())
        assertEquals("r7/media/with.mp4", rig.plays)
        assertEquals(true, rig.playback.state.value?.isPlaying)
        assertEquals(song.item.id, rig.queue.nowPlaying.value?.item?.id)
    }

    @Test
    fun `a singer switched off while the parts played is off on a TV too`() = rig { rig ->
        val song = rig.songs().first()
        val notices = mutableListOf<QueueNotice>()
        backgroundScope.launch { rig.queue.notices.collect { notices += it } }
        rig.queue.playNow(song)
        rig.karaoke.setSinger(Singer.OFF)
        assertEquals("the parts need no other file here", "r7/media/with.mp4", rig.plays)

        rig.playback.playsOnFlow.value = PlaysOn("Living room", showsPictures = true)
        rig.pageAnswers = false
        assertFalse("the page is silent", rig.queue.followTheDevice("Living room"))
        runCurrent()
        assertEquals("the film still has its picture", emptyList<QueueNotice>(), notices)

        rig.pageAnswers = true
        assertTrue(rig.queue.followTheDevice("Living room"))
        assertEquals("r7/media/without.mp4", rig.plays)
        assertFalse("the right file is not sent again", rig.queue.followTheDevice("Living room"))
        assertEquals(1, rig.queue.state.value.entries.size)
    }

    @Test
    fun `a song that needs its other file here stays paused when its TV went away by itself`() = rig { rig ->
        val song = rig.songs().first()
        rig.playback.playsOnFlow.value = PlaysOn("Living room", showsPictures = true)
        rig.queue.playNow(song)
        rig.karaoke.setSinger(Singer.OFF)
        rig.playback.seekTo(40_000)

        rig.playback.setPlaying(false)
        rig.playback.playsOnFlow.value = null

        assertTrue(rig.queue.followTheDevice(null))
        assertEquals("r7/media/without.mp4", rig.plays)
        assertEquals(40_000L, rig.playback.lastStartPositionMs)
        val waits = rig.playback.state.value
        assertEquals("nobody asked to hear it here", listOf(false, false), listOf(waits?.wantsToPlay, waits?.isPlaying))
    }

    @Test
    fun `a jump made while the page is asked for another file is where that file starts`() = rig { rig ->
        val song = rig.songs().first()
        rig.queue.playNow(song)
        rig.karaoke.setSinger(Singer.OFF)
        rig.playback.playsOnFlow.value = PlaysOn("Living room", showsPictures = true)

        assertTrue(
            rig.whileThePageIsAsked({ rig.queue.followTheDevice("Living room") }) { rig.playback.seekTo(40_000) },
        )
        assertEquals("r7/media/without.mp4", rig.plays)
        assertEquals("after a change of device", 40_000L, rig.playback.lastStartPositionMs)

        rig.karaoke.setSinger(Singer.ON)
        assertTrue(
            rig.whileThePageIsAsked({ rig.queue.switchCurrentMode(song.item.id) }) { rig.playback.seekTo(15_000) },
        )
        assertEquals("r7/media/with.mp4", rig.plays)
        assertEquals("after the singer is back", 15_000L, rig.playback.lastStartPositionMs)
    }

    @Test
    fun `the other file starts where the song is by then, not where it was before the choice`() = rig { rig ->
        val song = rig.songs().first()
        rig.queue.playNow(song)
        rig.playback.seekTo(174)
        rig.karaoke.setSinger(Singer.OFF)
        rig.playback.playsOnFlow.value = PlaysOn("Living room", showsPictures = true)
        rig.whileTheDiskIsAsked = {
            rig.whileTheDiskIsAsked = {}
            rig.playback.seekTo(45_000)
        }

        assertTrue(rig.queue.followTheDevice("Living room"))

        assertEquals("r7/media/without.mp4", rig.plays)
        assertEquals(45_000L, rig.playback.lastStartPositionMs)
    }

    @Test
    fun `the queue keeps the id, so it plays after the page has moved everything`() = rig { rig ->
        val song = rig.songs().first()
        rig.queue.playNow(song)
        rig.release = "r8"

        rig.playLater(rig.queue.state.value.entries.single().item)

        assertEquals("r8/media/with.mp4", rig.plays)
        val written = rig.queue.state.value.entries.single().item.toBackup().toString()
        assertFalse(written, "songs.example" in written)
    }

    @Test
    fun `a page that does not answer is told as that`() = rig { rig ->
        val song = rig.songs().first()
        rig.pageAnswers = false

        assertFalse(rig.queue.playNow(song))
        runCurrent()

        assertEquals(listOf(Refusal.SongNotFound), rig.refused.map { it.reason })
    }

    @Test
    fun `a report holds neither the address nor the songs`() = rig { rig ->
        rig.songs()
        val sample = "karaoke:tin-boat 錫船 · Tin boat by 無名 · Nobody " +
            "https://karaoke.totum.invalid/tin-boat " +
            "https://songs.example/sing/songs/r7/tin-boat.json " +
            "https://songs.example/sing/songs/r7/tin-boat.jpg " +
            "https://songs.example/sing/songs/r7/tin-boat/with.mp4 " +
            "title=錫船 · Tin boat, \"無名 · Nobody\""

        listOf(false, true).forEach { keepIdentifiers ->
            val redactor = reportRedactorFor(
                "",
                "",
                "",
                builtInBase = "",
                keepIdentifiers = keepIdentifiers,
                karaoke = rig.karaoke.settings.value,
            )

            val said = redactor.redact(sample)

            listOf("tin-boat", "Tin boat", "Nobody", "songs.example").forEach {
                assertFalse("keepIdentifiers=$keepIdentifiers, $it in: $said", it in said)
            }
            assertTrue(said, " by " in said)
        }
    }

    @Test
    fun `a picture is found through a list read once`() = rig { rig ->
        assertEquals("https://songs.example/sing/songs/r7/tin-boat.jpg", rig.karaoke.pictureOf(tinBoat)?.value)
        rig.pageAnswers = false
        assertEquals("https://songs.example/sing/songs/r7/tin-boat.jpg", rig.karaoke.pictureOf(tinBoat)?.value)
        rig.karaoke.setAddress("")
        assertEquals(null, rig.karaoke.pictureOf(tinBoat))
        assertFalse(rig.karaoke.settings.value.isOn)
    }

    private val tune = PlayableItem(
        MediaItem(
            id = MediaItemId("tune"),
            sourceId = SourceId("s"),
            title = "A tune",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://audio.example/tune.mp3"),
            contentKind = MediaContentKind.MUSIC,
        ),
        PlayHandle.Podcast(),
    )
    private val otherTune = tune.copy(item = tune.item.copy(id = MediaItemId("other-tune")))

    @Test
    fun `a choice made while the page is asked for the next song wins`() = rig { rig ->
        rig.queue.playAll(listOf(tune) + rig.songs())
        runCurrent()

        val armed = rig.whileThePageIsAsked({ rig.queue.armNext(allowStream = true) }) {
            assertTrue(rig.playLater(otherTune))
        }

        assertFalse("the song was put in line behind a newer choice", armed)
        assertNull(rig.playback.armedItem)
        assertFalse(rig.queue.adoptCrossover(MediaItemId("karaoke:tin-boat")))
    }

    @Test
    fun `the next song is put in line, and the page is not asked where nothing may stream`() = rig { rig ->
        rig.queue.playAll(listOf(tune) + rig.songs())
        runCurrent()
        val before = rig.asks

        assertFalse(rig.queue.armNext(allowStream = false))
        assertEquals(before, rig.asks)

        assertTrue(rig.queue.armNext(allowStream = true))
        assertEquals("r7/media/with.mp4", rig.playback.armedItem?.mediaUrl?.value?.substringAfter("/songs/"))
    }

    @Test
    fun `a page that says no too late says nothing about the play that took over`() = rig { rig ->
        val song = rig.songs().first()

        val played = rig.whileThePageIsAsked({ rig.queue.playNow(song) }) {
            assertTrue(rig.playLater(tune))
            rig.pageAnswers = false
        }
        runCurrent()

        assertTrue("something plays, so this is no failure", played)
        assertEquals(emptyList<RefusedTap>(), rig.refused)
        assertEquals("tune", rig.queue.nowPlaying.value?.item?.id?.value)
        assertEquals("tune", rig.playback.lastItem?.id?.value)
    }

    @Test
    fun `a list that comes after the address was changed is not kept, and the new page is asked`() = rig { rig ->
        val songs = rig.whileThePageIsAsked({ rig.karaoke.songs() }) { rig.karaoke.setAddress("https://new.example") }

        assertEquals("https://new.example/songs/r7/tin-boat.jpg", songs.orNull()?.single()?.picture?.value)
        assertEquals("https://new.example/songs/r7/tin-boat.jpg", rig.karaoke.pictureOf(tinBoat)?.value)
    }

    @Test
    fun `a list that comes after the page was turned off leaves nothing behind`() = rig { rig ->
        val songs = rig.whileThePageIsAsked({ rig.karaoke.songs() }) { rig.karaoke.setAddress("") }

        assertEquals(KaraokeAnswer.No(KaraokeProblem.NO_ADDRESS), songs)
        assertNull(rig.karaoke.pictureOf(tinBoat))
        assertFalse("karaoke:tin-boat" in rig.karaoke.settings.value.onceSeen)
    }

    @Test
    fun `a report still leaves out an earlier page and a song that was taken off it`() = rig { rig ->
        rig.songs()
        rig.songId = "wool-lamp"
        rig.songs()
        rig.karaoke.setAddress("https://new.example")
        rig.karaoke.setAddress("")
        val redactor = reportRedactorFor("", "", "", builtInBase = "", karaoke = rig.karaoke.settings.value)

        val said = redactor.redact(
            "karaoke:tin-boat 錫船 · Tin boat, songs.example/sing, karaoke:wool-lamp, new.example",
        )

        listOf("tin-boat", "Tin boat", "songs.example", "wool-lamp", "new.example")
            .forEach { assertFalse("$it in: $said", it in said) }
    }

    @Test
    fun `a line of the log that cuts a long title does not bring its first words into a report`() = rig { rig ->
        val title = "Wool lamps on a made-up river at night, the second version, sung more slowly"
        val song = rig.songs().first().let { it.copy(item = it.item.copy(title = title)) }
        Breadcrumbs.clear()

        rig.queue.playAll(listOf(tune, song, otherTune))
        runCurrent()
        rig.queue.playNextInQueue()
        rig.nowMs += 60_000
        rig.queue.playInsteadOfCurrent(rig.queue.state.value.entries.last())
        rig.pageAnswers = false
        rig.playLater(song)
        runCurrent()

        val log = Breadcrumbs.snapshot().joinToString("\n") { it.message }
        val knows = rig.karaoke.settings.value.run { copy(names = names + title) }
        val said = reportRedactorFor("", "", "", builtInBase = "", karaoke = knows).redact(log)
        assertTrue(said, "starting \"${KaraokeIds.UNNAMED}\"" in said)
        assertTrue(said, "told the user \"${KaraokeIds.UNNAMED}\"" in said)
        assertFalse(said, "Wool lamps" in said)
    }

    @Test
    fun `a song that was only looked up is left out of a report too`() = rig { rig ->
        val song = rig.songs().first()
        val fresh = Rig(this)
        assertFalse("karaoke:tin-boat" in fresh.karaoke.settings.value.secrets)

        fresh.queue.playNow(song)

        assertTrue("karaoke:tin-boat" in fresh.karaoke.settings.value.secrets)
    }

    @Test
    fun `only not found and gone mean that there is no page there`() = rig { rig ->
        rig.pageAnswers = false
        val told = listOf(404, 410, 500, 503, 403, null).associateWith {
            rig.status = it
            (rig.karaoke.songs() as KaraokeAnswer.No).why
        }

        assertEquals(setOf(404, 410), told.filterValues { it == KaraokeProblem.NOT_THERE }.keys)
        assertEquals(setOf(500, 503, 403, null), told.filterValues { it == KaraokeProblem.NO_ANSWER }.keys)
    }

    @Test
    fun `a device is told the page and the choice of singer, and a song read before keeps its name`() = rig { rig ->
        assertNull("nothing was read yet", rig.karaoke.known(KaraokeIds.id(tinBoat)))
        rig.songs()
        rig.karaoke.setSinger(Singer.OFF)

        assertEquals(KaraokePageAsk("https://songs.example/sing/", singer = false), rig.karaoke.page())
        assertEquals("錫船 · Tin boat", rig.karaoke.known(KaraokeIds.id(tinBoat))?.item?.title)

        rig.karaoke.setAddress("")
        assertNull("the page is turned off", rig.karaoke.page())
    }

    @Test
    fun `a page that does not answer is asked once for a list of rows, and again after a while`() = rig { rig ->
        rig.pageAnswers = false
        repeat(5) { assertNull(rig.karaoke.pictureOf(tinBoat)) }
        assertEquals(1, rig.asks)

        rig.nowMs += 31_000
        assertNull(rig.karaoke.pictureOf(tinBoat))
        assertEquals(2, rig.asks)

        rig.pageAnswers = true
        assertNull("the page was asked a moment ago", rig.karaoke.pictureOf(tinBoat))
        assertEquals("Try again asks at once", 1, rig.songs().size)
        assertEquals("https://songs.example/sing/songs/r7/tin-boat.jpg", rig.karaoke.pictureOf(tinBoat)?.value)
    }

    private val tinBoat = requireNotNull(KaraokeSongId.parse("tin-boat"))

    private fun madeUpIndex(release: String, id: String) = """
        {"format":1,"songs":[{"id":"$id","title":{"zh":"錫船","en":"Tin boat"},
        "credit":{"zh":"無名","en":"Nobody"},"seconds":60,
        "picture":"$release/$id.jpg","data":"$release/$id.json"}]}
    """

    private companion object {
        fun file(kind: String, type: String, content: String, name: String) =
            """{"address":"media/$name","bytes":9,"type":"$type","seconds":60,"kind":"$kind","content":"$content",
                "speed":"normal","key":"original","songStartsAt":${if (kind == "film") 2.5 else 0.0}}"""

        val MADE_UP_SONG = """{"format":1,"id":"tin-boat","files":[
            ${file("film", "video/mp4", "withSinger", "with.mp4")},
            ${file("film", "video/mp4", "withoutSinger", "without.mp4")},
            ${file("sound", "audio/mpeg", "withSinger", "with.mp3")},
            ${file("sound", "audio/mpeg", "withoutSinger", "without.mp3")}]}"""
    }
}

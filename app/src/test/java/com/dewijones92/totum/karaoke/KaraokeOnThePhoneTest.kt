package com.dewijones92.totum.karaoke

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.diagnostics.reportRedactorFor
import com.dewijones92.totum.domain.KaraokeSongId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.Refusal
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.PlaysOn
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PictureRule
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.RefusedTap
import com.dewijones92.totum.settings.InMemoryAppPreferences
import com.dewijones92.totum.settings.PlaybackMode
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        var pageAnswers = true
        private var nowMs = 1_000_000L
        val karaoke = Karaoke(choices, { address -> answer(address) })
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
            pictureRule = rule,
            lookUpKaraoke = karaoke::lookUp,
        )

        init {
            test.backgroundScope.launch { queue.refusedTaps.collect { refused += it } }
            test.runCurrent()
        }

        private fun answer(address: HttpUrl): FetchResult = when {
            !pageAnswers -> FetchResult.Failure("timed out")
            address.value.endsWith("/songs/index.json") -> FetchResult.Success(madeUpIndex(release))
            else -> FetchResult.Success(MADE_UP_SONG)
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
        val redactor = reportRedactorFor("", "", "", builtInBase = "", karaoke = rig.karaoke.settings.value.secrets)

        val said = redactor.redact(
            "karaoke:tin-boat 錫船 · Tin boat by 無名 · Nobody from " +
                "https://songs.example/sing/songs/r7/tin-boat/with.mp4",
        )

        listOf("tin-boat", "Tin boat", "Nobody", "songs.example").forEach { assertFalse("$it in: $said", it in said) }
        assertTrue(said, " by " in said)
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

    private val tinBoat = requireNotNull(KaraokeSongId.parse("tin-boat"))

    private fun madeUpIndex(release: String) = """
        {"format":1,"songs":[{"id":"tin-boat","title":{"zh":"錫船","en":"Tin boat"},
        "credit":{"zh":"無名","en":"Nobody"},"seconds":60,
        "picture":"$release/tin-boat.jpg","data":"$release/tin-boat.json"}]}
    """

    private companion object {
        fun file(kind: String, type: String, content: String, name: String) =
            """{"address":"media/$name","bytes":9,"type":"$type","seconds":60,"kind":"$kind","content":"$content",
                "speed":"normal","key":"original"}"""

        val MADE_UP_SONG = """{"format":1,"id":"tin-boat","files":[
            ${file("film", "video/mp4", "withSinger", "with.mp4")},
            ${file("film", "video/mp4", "withoutSinger", "without.mp4")},
            ${file("sound", "audio/mpeg", "withSinger", "with.mp3")},
            ${file("sound", "audio/mpeg", "withoutSinger", "without.mp3")}]}"""
    }
}

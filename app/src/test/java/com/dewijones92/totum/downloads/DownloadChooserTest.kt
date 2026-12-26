package com.dewijones92.totum.downloads

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.downloads.home.FakeHomeApi
import com.dewijones92.totum.downloads.home.HomeDownloads
import com.dewijones92.totum.downloads.home.NoHomeNotices
import com.dewijones92.totum.downloads.home.PhoneSide
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.settings.DownloadChoice
import com.dewijones92.totum.settings.DownloadPlace
import com.dewijones92.totum.settings.InMemoryAppPreferences
import com.dewijones92.totum.video.PictureLimit
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadChooserTest {

    private val video = MediaItem(
        id = MediaItemId("pimmy"),
        sourceId = SourceId("pimmy"),
        title = "Pimmy",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://www.youtube.com/watch?v=pimmy"),
    )
    private val episode = video.copy(id = MediaItemId("ep"), mediaUrl = HttpUrl.of("https://feed.test/ep.mp3"))

    private class Rig(
        scope: TestScope,
        withHome: Boolean = false,
        metered: Boolean = false,
        limit: PictureLimit? = null,
    ) {
        val prefs = InMemoryAppPreferences()
        val downloads = FakeDownloadManager()
        val api = FakeHomeApi()
        val home = HomeDownloads(
            api.takeIf { withHome },
            PhoneSide({ null }, { emptyList() }, { true }),
            downloads,
            Operations(),
            NoHomeNotices,
            scope,
        )
        val chooser = DownloadChooser(prefs, downloads, scope, home, { metered }, limitOf = { limit })
        val asked = mutableListOf<DownloadChooser.Ask>()

        init {
            scope.backgroundScope.launch(
                UnconfinedTestDispatcher(scope.testScheduler)
            ) { chooser.asks.collect { asked += it } }
        }
    }

    @Test
    fun `something with a picture asks, and a remembered choice is used without asking`() = runTest {
        val rig = Rig(this)
        rig.chooser.request(video)
        testScheduler.advanceUntilIdle()
        assertEquals(1, rig.asked.size)
        assertEquals(emptyList<Pair<MediaItemId, Boolean>>(), rig.downloads.requested)

        rig.chooser.choose(rig.asked.single(), DownloadChoice.Video(720), DownloadPlace.PHONE, remember = true)
        testScheduler.advanceUntilIdle()
        rig.chooser.request(video.copy(id = MediaItemId("next")))
        testScheduler.advanceUntilIdle()

        assertEquals(1, rig.asked.size)
        assertEquals(listOf<Int?>(720, 720), rig.downloads.requestedHeights)
        assertEquals(DownloadChoice.Video(720), rig.prefs.settings.value.downloadChoice)
    }

    @Test
    fun `a long-press asks anyway, and a remembered sound choice does not answer a video entry`() = runTest {
        val rig = Rig(this)
        rig.prefs.setDownloadChoice(DownloadChoice.Sound)

        rig.chooser.request(video, askAnyway = true)
        rig.chooser.request(video, videoOnly = true)
        testScheduler.advanceUntilIdle()

        assertEquals(2, rig.asked.size)
    }

    @Test
    fun `something with no picture downloads at once, in full`() = runTest {
        val rig = Rig(this)
        rig.chooser.request(episode)
        testScheduler.advanceUntilIdle()

        assertEquals(0, rig.asked.size)
        assertEquals(listOf(MediaItemId("ep") to false), rig.downloads.requested)
        assertNull(rig.downloads.requestedHeights.single())
    }

    @Test
    fun `a torrent's film is one file, so nothing is asked and nothing offered it cannot keep`() = runTest {
        val rig = Rig(this)
        val film = video.copy(
            id = MediaItemId("torrent:h:1"),
            mediaUrl = HttpUrl.of("https://home.test/ts/stream/Night.of.the.Living.Dead.1968.mkv?link=h&index=1&play"),
        )
        rig.chooser.request(film)
        testScheduler.advanceUntilIdle()

        assertEquals(0, rig.asked.size)
        assertEquals(listOf(MediaItemId("torrent:h:1") to false), rig.downloads.requested)
    }

    @Test
    fun `a film beyond this device is asked about first, and can still be downloaded`() = runTest {
        val limit = PictureLimit("HEVC 10-bit", 3840, 2160, 1080)
        val rig = Rig(this, limit = limit)
        val film = video.copy(
            id = MediaItemId("jellyfin:0123456789abcdef"),
            mediaUrl = HttpUrl.of("https://home.test/jellyfin/stream/0123456789abcdef.mkv"),
        )
        rig.chooser.request(film)
        testScheduler.advanceUntilIdle()

        val ask = rig.asked.single()
        assertEquals(limit, ask.limit)
        assertEquals(false, ask.askWhere)
        assertEquals(emptyList<Pair<MediaItemId, Boolean>>(), rig.downloads.requested)

        rig.chooser.choose(ask, null, DownloadPlace.PHONE, remember = false)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(film.id to false), rig.downloads.requested)
    }

    @Test
    fun `a remembered choice still asks when the picture is beyond this device, but not when it goes home`() = runTest {
        val limit = PictureLimit("VP9", 3840, 2160, 1080)
        val rig = Rig(this, withHome = true, limit = limit)
        rig.prefs.setDownloadChoice(DownloadChoice.Video(null))
        rig.prefs.setDownloadPlace(DownloadPlace.PHONE)
        rig.chooser.request(video)
        testScheduler.advanceUntilIdle()
        assertEquals(limit, rig.asked.single().limit)

        rig.prefs.setDownloadPlace(DownloadPlace.HOME)
        rig.chooser.request(video.copy(id = MediaItemId("two")))
        testScheduler.advanceUntilIdle()
        assertEquals(1, rig.asked.size)
    }

    @Test
    fun `a selection uses the remembered choice, and asks only when nothing is remembered`() = runTest {
        val rig = Rig(this)
        val two = listOf(video, video.copy(id = MediaItemId("second")))

        assertEquals(false, rig.chooser.requestAllRemembered(two))
        rig.prefs.setDownloadChoice(DownloadChoice.Video(480))
        assertEquals(true, rig.chooser.requestAllRemembered(two))
        testScheduler.advanceUntilIdle()

        assertEquals(0, rig.asked.size)
        assertEquals(listOf<Int?>(480, 480), rig.downloads.requestedHeights)
    }

    @Test
    fun `a song is always its sound, whatever video choice is remembered, alone or in a selection`() = runTest {
        val rig = Rig(this)
        rig.prefs.setDownloadChoice(DownloadChoice.Video(720))
        val song = video.copy(
            id = MediaItemId("song"),
            contentKind = com.dewijones92.totum.domain.MediaContentKind.MUSIC
        )

        rig.chooser.request(song)
        rig.chooser.requestAllRemembered(listOf(song.copy(id = MediaItemId("song2"))))
        testScheduler.advanceUntilIdle()

        assertEquals(0, rig.asked.size)
        assertEquals(listOf(MediaItemId("song") to true, MediaItemId("song2") to true), rig.downloads.requested)
    }

    @Test
    fun `the choice survives being stored`() {
        listOf(DownloadChoice.Sound, DownloadChoice.Video(null), DownloadChoice.Video(1080)).forEach {
            assertEquals(it, DownloadChoice.parse(it.stored))
        }
        assertNull(DownloadChoice.parse("rubbish"))
    }

    @Test
    fun `with a home server, even a podcast asks where, and on mobile data home is suggested`() = runTest {
        val rig = Rig(this, withHome = true, metered = true)
        rig.chooser.request(episode)
        testScheduler.advanceUntilIdle()
        val ask = rig.asked.single()
        assertEquals(false, ask.askWhat)
        assertEquals(true, ask.askWhere)
        assertEquals(DownloadPlace.HOME, ask.suggestedPlace)

        rig.chooser.choose(ask, null, DownloadPlace.HOME, remember = true)
        testScheduler.advanceUntilIdle()
        assertEquals("ep", rig.api.started.single().item.itemId)
        assertEquals(emptyList<Pair<MediaItemId, Boolean>>(), rig.downloads.requested)
        assertEquals(DownloadPlace.HOME, rig.prefs.settings.value.downloadPlace)
    }

    @Test
    fun `a remembered place and choice ask nothing, and without a home server nothing asks where`() = runTest {
        val rig = Rig(this, withHome = true)
        rig.prefs.setDownloadChoice(DownloadChoice.Video(480))
        rig.prefs.setDownloadPlace(DownloadPlace.HOME)
        rig.chooser.request(video)
        testScheduler.advanceUntilIdle()
        assertEquals(0, rig.asked.size)
        assertEquals(480, rig.api.started.single().maxHeight)

        val plain = Rig(this)
        plain.chooser.request(episode)
        testScheduler.advanceUntilIdle()
        assertEquals(0, plain.asked.size)
        assertEquals(listOf(MediaItemId("ep") to false), plain.downloads.requested)
    }

    @Test
    fun `without asking, a remembered choice is used and nothing is put to the person`() = runTest {
        val rig = Rig(this)
        rig.prefs.setDownloadChoice(DownloadChoice.Video(720))

        val started = rig.chooser.requestWithoutAsking(listOf(video), "a notification")
        testScheduler.advanceUntilIdle()

        assertEquals(1, started)
        assertEquals(0, rig.asked.size)
        assertEquals(listOf<Int?>(720), rig.downloads.requestedHeights)
    }

    @Test
    fun `without asking and with nothing remembered, a video takes its sound, the cheap default`() = runTest {
        val rig = Rig(this)

        rig.chooser.requestWithoutAsking(listOf(video, episode), "a notification")
        testScheduler.advanceUntilIdle()

        assertEquals(0, rig.asked.size)
        assertEquals(listOf(MediaItemId("pimmy") to true, MediaItemId("ep") to false), rig.downloads.requested)
    }

    @Test
    fun `without asking, a home server and no remembered place still ask nothing`() = runTest {
        val rig = Rig(this, withHome = true)
        rig.prefs.setDownloadChoice(DownloadChoice.Sound)

        rig.chooser.requestWithoutAsking(listOf(video), "a notification")
        testScheduler.advanceUntilIdle()

        assertEquals("the where-question needs a dialog too", 0, rig.asked.size)
        assertEquals(listOf(MediaItemId("pimmy") to true), rig.downloads.requested)
    }
}

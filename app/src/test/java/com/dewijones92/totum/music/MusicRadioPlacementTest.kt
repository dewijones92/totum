package com.dewijones92.totum.music

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.data.radio.RadioVariety
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayReason
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.innertube.music.MusicResult
import com.dewijones92.totum.innertube.music.MusicSong
import com.dewijones92.totum.innertube.music.RadioBatch
import com.dewijones92.totum.innertube.music.RadioSeed
import com.dewijones92.totum.innertube.music.YouTubeMusicCatalogue
import com.dewijones92.totum.innertube.music.fake.FakeYouTubeMusicCatalogue
import com.dewijones92.totum.innertube.music.fake.FakeYouTubeMusicCatalogue.Companion.TOKEN
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlacementChooser
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.settings.InMemoryAppPreferences
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MusicRadioPlacementTest {

    private fun song(id: String) = MusicSong(
        videoId = id,
        title = "song $id",
        artist = "someone",
        album = null,
        durationSeconds = 180,
        thumbnailUrl = null,
        watchUrl = HttpUrl.of("https://www.youtube.com/watch?v=$id"),
    )

    private fun batch(prefix: String, count: Int, next: Int?) =
        RadioBatch((1..count).map { song("$prefix$it") }, next?.let { "$TOKEN$it" })

    private fun podcast(id: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("feed"),
            title = id,
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://feeds.example.com/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private class Rig(scope: TestScope, catalogue: YouTubeMusicCatalogue, answer: PlayPlacement? = null) {
        val work = CoroutineScope(scope.coroutineContext + SupervisorJob())
        val controller = FakePlaybackController()
        val prefs = InMemoryAppPreferences()
        val chooser = PlacementChooser(prefs)
        val asked = mutableListOf<String>()
        val queue = PlaybackQueue(
            controller = controller,
            launcher = VideoPlaybackLauncher(
                VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
                controller,
                FakeYouTubeWatchHistory(),
                InMemoryPlayHistoryStore(),
            ),
            scope = work,
        )
        val radio = MusicRadio(
            catalogue,
            queue,
            work,
            placementChooser = chooser,
            variety = { RadioVariety.FAMILIAR },
        )

        init {
            work.launch {
                chooser.asks.collect { ask ->
                    asked += ask.entryPoint
                    if (answer == null) chooser.dismissed(ask) else chooser.choose(ask, answer)
                }
            }
        }

        fun ids() = queue.state.value.entries.map { it.item.item.id.value.substringAfter("v=") }

        fun reasonFor(id: String) =
            controller.playReasons.last { it.first.value.substringAfter("v=") == id }.second

        fun radioIds() =
            queue.state.value.entries.filter { it.group?.id == radio.activeGroupId }
                .map { it.item.item.id.value.substringAfter("v=") }
    }

    private fun TestScope.oneBatchRig(answer: PlayPlacement) =
        Rig(this, FakeYouTubeMusicCatalogue(radioBatches = listOf(batch("a", 4, next = 1))), answer)

    private suspend fun TestScope.withSomethingPlaying(rig: Rig) {
        runCurrent()
        rig.queue.playNow(podcast("now"))
        rig.queue.enqueue(podcast("x"))
        advanceUntilIdle()
    }

    @Test
    fun `a radio started after this one files behind what is playing and leaves it playing`() = runTest {
        val rig = oneBatchRig(PlayPlacement.AFTER_CURRENT)
        withSomethingPlaying(rig)

        val started = rig.radio.start(RadioSeed.forSong("seed"), "Feeling Good")
        advanceUntilIdle()

        assertTrue(started)
        assertEquals(listOf("now", "a1", "a2", "a3", "a4", "x"), rig.ids())
        assertEquals(0, rig.queue.state.value.currentIndex)
        assertEquals(listOf("radio start"), rig.asked)
        rig.work.cancel()
    }

    @Test
    fun `a radio started at the end of the queue files behind everything and leaves what is playing`() = runTest {
        val rig = oneBatchRig(PlayPlacement.END)
        withSomethingPlaying(rig)

        rig.radio.start(RadioSeed.forSong("seed"), "Feeling Good")
        advanceUntilIdle()

        assertEquals(listOf("now", "x", "a1", "a2", "a3", "a4"), rig.ids())
        assertEquals(0, rig.queue.state.value.currentIndex)
        rig.work.cancel()
    }

    @Test
    fun `a radio started now plays at once, as a radio always did`() = runTest {
        val rig = oneBatchRig(PlayPlacement.NOW)
        withSomethingPlaying(rig)

        rig.radio.start(RadioSeed.forSong("seed"), "Feeling Good")
        advanceUntilIdle()

        assertEquals(listOf("now", "a1", "a2", "a3", "a4", "x"), rig.ids())
        assertEquals(1, rig.queue.state.value.currentIndex)
        rig.work.cancel()
    }

    @Test
    fun `the song a started radio opens with is the person's, and the next one is the radio carrying on`() = runTest {
        PlayPlacement.entries.forEach { placement ->
            val rig = oneBatchRig(placement)

            rig.radio.start(RadioSeed.forSong("seed"), "Feeling Good", placement)
            advanceUntilIdle()
            val station = rig.queue.state.value.current?.group?.title
            assertEquals("$placement", PlayReason.Radio(station, carriedOn = false), rig.reasonFor("a1"))

            rig.queue.playNextInQueue()
            advanceUntilIdle()
            assertEquals("$placement", PlayReason.Radio(station, carriedOn = true), rig.reasonFor("a2"))
            rig.work.cancel()
        }
    }

    @Test
    fun `cancelling the question starts no radio, fetches nothing and leaves the queue alone`() = runTest {
        val catalogue = FakeYouTubeMusicCatalogue(radioBatches = listOf(batch("a", 4, next = 1)))
        val rig = Rig(this, catalogue, answer = null)
        withSomethingPlaying(rig)

        val started = rig.radio.start(RadioSeed.forSong("seed"), "Feeling Good")
        advanceUntilIdle()

        assertFalse(started)
        assertEquals(listOf("now", "x"), rig.ids())
        assertTrue("nothing was fetched: ${catalogue.radioRequests}", catalogue.radioRequests.isEmpty())
        assertFalse(rig.radio.isActive)
        rig.work.cancel()
    }

    @Test
    fun `a caller that names the placement is not asked`() = runTest {
        val rig = oneBatchRig(PlayPlacement.NOW)
        withSomethingPlaying(rig)

        rig.radio.start(RadioSeed.forSong("seed"), "Feeling Good", PlayPlacement.END)
        advanceUntilIdle()

        assertTrue("no question was shown: ${rig.asked}", rig.asked.isEmpty())
        assertEquals(listOf("now", "x", "a1", "a2", "a3", "a4"), rig.ids())
        rig.work.cancel()
    }

    @Test
    fun `a station placed at the end keeps appending its top-ups to the run and never asks again`() = runTest {
        val catalogue = FakeYouTubeMusicCatalogue(
            radioBatches = listOf(batch("a", 4, next = 1), batch("b", 5, next = 2)),
        )
        val rig = Rig(this, catalogue, PlayPlacement.END)
        withSomethingPlaying(rig)
        rig.radio.start(RadioSeed.forSong("seed"), "Feeling Good")
        advanceUntilIdle()

        rig.queue.jumpTo(rig.queue.state.value.entries.indexOfLast { it.group?.id == rig.radio.activeGroupId })
        advanceUntilIdle()

        assertEquals(listOf("now", "x", "a1", "a2", "a3", "a4", "b1", "b2", "b3", "b4", "b5"), rig.ids())
        assertEquals("asked once, at the start: ${rig.asked}", listOf("radio start"), rig.asked)
        assertEquals(2, catalogue.radioRequests.size)
        rig.work.cancel()
    }

    @Test
    fun `a station placed after this one does not top up while it is only waiting its turn`() = runTest {
        val catalogue = FakeYouTubeMusicCatalogue(
            radioBatches = listOf(batch("a", 20, next = 1), batch("b", 5, next = 2)),
        )
        val rig = Rig(this, catalogue, PlayPlacement.AFTER_CURRENT)
        withSomethingPlaying(rig)
        rig.radio.start(RadioSeed.forSong("seed"), "Feeling Good")
        advanceUntilIdle()

        assertEquals(20, rig.radioIds().size)
        assertEquals(1, catalogue.radioRequests.size)
        rig.work.cancel()
    }

    private fun perSeed(byVideo: Map<String, MusicResult<RadioBatch>>) =
        object : YouTubeMusicCatalogue by FakeYouTubeMusicCatalogue() {
            override suspend fun radio(seed: RadioSeed, continuation: String?): MusicResult<RadioBatch> =
                byVideo[seed.videoId] ?: MusicResult.Failure("no radio")
        }

    @Test
    fun `a mix asks too and goes where it was told`() = runTest {
        val catalogue = perSeed(
            mapOf(
                "x" to MusicResult.Success(RadioBatch(listOf(song("m"), song("m1")), null)),
                "y" to MusicResult.Success(RadioBatch(listOf(song("n"), song("n1")), null)),
            ),
        )
        val rig = Rig(this, catalogue, PlayPlacement.AFTER_CURRENT)
        withSomethingPlaying(rig)

        val started = rig.radio.startMix(listOf("x" to "Ex", "y" to "Why"))
        advanceUntilIdle()

        assertTrue(started)
        assertEquals(listOf("now", "m", "n", "m1", "n1", "x"), rig.ids())
        assertEquals(listOf("radio mix"), rig.asked)
        rig.work.cancel()
    }

    @Test
    fun `cancelling a mix queues nothing`() = runTest {
        val rig = Rig(this, perSeed(emptyMap()), answer = null)
        withSomethingPlaying(rig)

        assertFalse(rig.radio.startMix(listOf("x" to "Ex", "y" to "Why")))
        advanceUntilIdle()

        assertEquals(listOf("now", "x"), rig.ids())
        rig.work.cancel()
    }
}

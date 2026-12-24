package com.dewijones92.totum.music

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.radio.RadioVariety
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.innertube.music.MusicResult
import com.dewijones92.totum.innertube.music.MusicSong
import com.dewijones92.totum.innertube.music.RadioBatch
import com.dewijones92.totum.innertube.music.RadioSeed
import com.dewijones92.totum.innertube.music.YouTubeMusicCatalogue
import com.dewijones92.totum.innertube.music.fake.FakeYouTubeMusicCatalogue
import com.dewijones92.totum.innertube.music.fake.FakeYouTubeMusicCatalogue.Companion.TOKEN
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MusicRadioTest {

    private fun song(id: String, artist: String = "artist of $id") = MusicSong(
        videoId = id,
        title = "song $id",
        artist = artist,
        album = null,
        durationSeconds = 180,
        thumbnailUrl = null,
        watchUrl = HttpUrl.of("https://www.youtube.com/watch?v=$id"),
    )

    private fun batch(prefix: String, count: Int, next: Int?) =
        RadioBatch((1..count).map { song("$prefix$it") }, next?.let { "$TOKEN$it" })

    private class Rig(scope: TestScope, catalogue: FakeYouTubeMusicCatalogue) {
        val work = CoroutineScope(scope.coroutineContext + kotlinx.coroutines.SupervisorJob())
        val controller = FakePlaybackController()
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
        val radio = MusicRadio(catalogue, queue, work, variety = { RadioVariety.FAMILIAR })

        fun radioIds(): List<String> =
            queue.state.value.entries.filter { it.group?.id == radio.activeGroupId }.map { it.item.item.id.value }
    }

    @Test
    fun `starting a radio queues its first batch as music, inserted after what is playing`() = runTest {
        val catalogue = FakeYouTubeMusicCatalogue(radioBatches = listOf(batch("a", 10, next = 1)))
        val rig = Rig(this, catalogue)

        val started = rig.radio.start(RadioSeed.forSong("seed"), "Feeling Good")
        advanceUntilIdle()

        assertTrue(started)
        val entries = rig.queue.state.value.entries
        assertEquals(10, entries.size)
        assertTrue(entries.all { it.item.item.contentKind == MediaContentKind.MUSIC })
        assertEquals("Radio · Feeling Good", entries.first().group?.title)
        rig.work.cancel()
    }

    @Test
    fun `nearing the end of the radio fetches the next batch and appends it to the radio`() = runTest {
        val catalogue = FakeYouTubeMusicCatalogue(
            radioBatches = listOf(batch("a", 4, next = 1), batch("b", 5, next = 2)),
        )
        val rig = Rig(this, catalogue)
        rig.radio.start(RadioSeed.forSong("seed"), "Feeling Good")
        advanceUntilIdle()

        rig.queue.jumpTo(1)
        advanceUntilIdle()

        assertEquals(9, rig.radioIds().size)
        assertEquals(
            listOf(RadioSeed.forSong("seed") to null, RadioSeed.forSong("seed") to "${TOKEN}1"),
            catalogue.radioRequests
        )
        rig.work.cancel()
    }

    @Test
    fun `plenty left ahead means no fetch`() = runTest {
        val catalogue = FakeYouTubeMusicCatalogue(
            radioBatches = listOf(batch("a", 20, next = 1), batch("b", 5, next = 2)),
        )
        val rig = Rig(this, catalogue)
        rig.radio.start(RadioSeed.forSong("seed"), "Feeling Good")
        advanceUntilIdle()

        rig.queue.jumpTo(2)
        advanceUntilIdle()

        assertEquals(1, catalogue.radioRequests.size)
        rig.work.cancel()
    }

    @Test
    fun `songs the radio already offered are not offered again`() = runTest {
        val repeat = RadioBatch(listOf(song("a1"), song("a2"), song("c1")), "${TOKEN}2")
        val catalogue = FakeYouTubeMusicCatalogue(radioBatches = listOf(batch("a", 3, next = 1), repeat))
        val rig = Rig(this, catalogue)
        rig.radio.start(RadioSeed.forSong("seed"), "Feeling Good")
        advanceUntilIdle()
        rig.queue.remove(rig.queue.state.value.entries.first { it.item.item.id.value.endsWith("a3") })

        rig.queue.jumpTo(0)
        advanceUntilIdle()

        val ids = rig.radioIds().map { it.substringAfter("v=") }
        assertEquals(listOf("a1", "a2", "c1"), ids)
        rig.work.cancel()
    }

    @Test
    fun `playing something outside the radio pauses its top-ups, and coming back resumes them`() = runTest {
        val catalogue = FakeYouTubeMusicCatalogue(
            radioBatches = listOf(batch("a", 4, next = 1), batch("b", 5, next = 2)),
        )
        val rig = Rig(this, catalogue)
        rig.radio.start(RadioSeed.forSong("seed"), "Feeling Good")
        advanceUntilIdle()
        val requestsBefore = catalogue.radioRequests.size
        rig.queue.enqueue(song("other").toPlayable(MusicSources.radio("x")))
        rig.queue.jumpTo(rig.queue.state.value.entries.lastIndex)
        advanceUntilIdle()

        assertTrue("still a radio", rig.radio.isActive)
        val whileAway = catalogue.radioRequests.size

        val group = rig.radio.activeGroupId
        rig.queue.jumpTo(rig.queue.state.value.entries.indexOfLast { it.group?.id == group })
        advanceUntilIdle()

        assertEquals("no fetching while away", requestsBefore, whileAway)
        assertTrue("fetching again once back in it", catalogue.radioRequests.size > whileAway)
        rig.work.cancel()
    }

    @Test
    fun `when YouTube offers no more, the radio carries on from its last song`() = runTest {
        val catalogue = FakeYouTubeMusicCatalogue(radioBatches = listOf(batch("a", 3, next = null)))
        val rig = Rig(this, catalogue)
        rig.radio.start(RadioSeed.forSong("seed"), "Feeling Good")
        advanceUntilIdle()

        val reseeded = catalogue.radioRequests.drop(1).map { it.first }
        assertEquals(RadioSeed.forSong("a3"), reseeded.firstOrNull())
        assertTrue(rig.radio.isActive)
        rig.work.cancel()
    }

    @Test
    fun `a radio carries on after the app restarts`() = runTest {
        val file = kotlin.io.path.createTempFile("radio", ".txt").toFile().apply { delete() }
        val catalogue = FakeYouTubeMusicCatalogue(
            radioBatches = listOf(batch("a", 10, next = 1), batch("b", 5, next = 2)),
        )
        val work = CoroutineScope(coroutineContext + kotlinx.coroutines.SupervisorJob())
        val queue = Rig(this, catalogue).queue
        val first = MusicRadio(catalogue, queue, work, file = file, variety = { RadioVariety.FAMILIAR })
        first.start(RadioSeed.forSong("seed"), "Feeling Good")
        advanceUntilIdle()

        val again = MusicRadio(catalogue, queue, work, file = file, variety = { RadioVariety.FAMILIAR })
        advanceUntilIdle()

        assertEquals("radio:RDAMVMseed", again.activeGroupId)
        work.cancel()
        file.delete()
    }

    @Test
    fun `a radio that YouTube cannot start says so and queues nothing`() = runTest {
        val rig = Rig(this, FakeYouTubeMusicCatalogue(radioBatches = emptyList()))

        val started = rig.radio.start(RadioSeed.forSong("seed"), "Feeling Good")
        advanceUntilIdle()

        assertFalse(started)
        assertTrue(rig.queue.state.value.entries.isEmpty())
        rig.work.cancel()
    }

    private fun perSeed(byVideo: Map<String, MusicResult<RadioBatch>>) =
        object : YouTubeMusicCatalogue by FakeYouTubeMusicCatalogue() {
            val asked = mutableListOf<Pair<RadioSeed, String?>>()
            override suspend fun radio(seed: RadioSeed, continuation: String?): MusicResult<RadioBatch> {
                asked += seed to continuation
                return byVideo[seed.videoId] ?: MusicResult.Failure("no radio")
            }
        }

    @Test
    fun `a mix plays the seeds' radios in turns as one radio, a failed seed left out, topped up`() = runTest {
        val catalogue = perSeed(
            mapOf(
                "x" to MusicResult.Success(RadioBatch(listOf(song("x"), song("x1"), song("x2")), "${TOKEN}1")),
                "y" to MusicResult.Success(RadioBatch(listOf(song("y"), song("x1"), song("y1")), null)),
            ),
        )
        val rig = Rig(this, FakeYouTubeMusicCatalogue())
        val radio = MusicRadio(catalogue, rig.queue, rig.work, variety = { RadioVariety.FAMILIAR })

        val started = radio.startMix(listOf("x" to "Ex", "y" to "Why", "z" to "Zed"))
        advanceUntilIdle()

        assertTrue(started)
        val entries = rig.queue.state.value.entries
        assertEquals(listOf("x", "y", "x1", "x2", "y1"), entries.map { it.item.item.id.value })
        assertEquals("radio:mix:x+y+z", entries.first().group?.id)
        assertEquals("Radio · Ex, Why + 1 more", entries.first().group?.title)
        assertTrue(radio.describe().contains("continuation=yes"))
        rig.work.cancel()
    }

    private fun busy(count: Int, artist: String = "Busy Band", prefix: String = "busy") =
        (1..count).map { song("$prefix$it", artist) }

    @Test
    fun `a start batch with six songs by one other artist queues three of them, and still counts all six as offered`() =
        runTest {
            val first = listOf(song("seed", "Seed Singer")) + busy(6) + listOf(song("o1"), song("o2"))
            val catalogue = FakeYouTubeMusicCatalogue(radioBatches = listOf(RadioBatch(first, "${TOKEN}1")))
            val rig = Rig(this, catalogue)

            rig.radio.start(RadioSeed.forSong("seed"), "Feeling Good")
            advanceUntilIdle()

            val queued = rig.queue.state.value.entries.map { it.item.item.id.value }
            assertEquals(listOf("seed", "busy1", "busy2", "busy3", "o1", "o2"), queued)
            assertTrue(rig.radio.describe(), rig.radio.describe().contains("offered=9"))
            rig.work.cancel()
        }

    @Test
    fun `the seed song's own artist keeps every song of a batch`() = runTest {
        val first = listOf(song("seed", "Seed Singer")) + busy(6, artist = "Seed Singer", prefix = "own")
        val rig = Rig(this, FakeYouTubeMusicCatalogue(radioBatches = listOf(RadioBatch(first, null))))

        rig.radio.start(RadioSeed.forSong("seed"), "Feeling Good")
        advanceUntilIdle()

        assertEquals(7, rig.queue.state.value.entries.size)
        rig.work.cancel()
    }

    @Test
    fun `a top-up batch is capped per artist too, and the seed artist stays exempt in it`() = runTest {
        val first = listOf(song("seed", "Seed Singer"), song("a1"), song("a2"))
        val more = busy(5) + busy(4, artist = "Seed Singer", prefix = "own") + listOf(song("z1"))
        val catalogue = FakeYouTubeMusicCatalogue(
            radioBatches = listOf(RadioBatch(first, "${TOKEN}1"), RadioBatch(more, null)),
        )
        val rig = Rig(this, catalogue)
        rig.radio.start(RadioSeed.forSong("seed"), "Feeling Good")
        advanceUntilIdle()

        rig.queue.jumpTo(1)
        advanceUntilIdle()

        val queued = rig.queue.state.value.entries.map { it.item.item.id.value }
        assertEquals(
            listOf("seed", "a1", "a2", "busy1", "busy2", "busy3", "own1", "own2", "own3", "own4", "z1"),
            queued,
        )
        rig.work.cancel()
    }

    @Test
    fun `a mix caps each artist at three and keeps each seed's own artist whole`() = runTest {
        val catalogue = perSeed(
            mapOf(
                "x" to MusicResult.Success(
                    RadioBatch(listOf(song("x", "Ex Singer")) + busy(6, "Ex Singer", "ex") + busy(5), null),
                ),
                "y" to MusicResult.Success(
                    RadioBatch(listOf(song("y", "Why Singer")) + busy(4, prefix = "other"), null),
                ),
            ),
        )
        val rig = Rig(this, FakeYouTubeMusicCatalogue())
        val radio = MusicRadio(catalogue, rig.queue, rig.work, variety = { RadioVariety.FAMILIAR })

        radio.startMix(listOf("x" to "Ex", "y" to "Why"))
        advanceUntilIdle()

        val queued = rig.queue.state.value.entries.map { it.item.item.id.value }
        assertEquals(7, queued.count { it.startsWith("ex") || it == "x" })
        assertEquals(3, queued.count { it.startsWith("busy") || it.startsWith("other") })
        rig.work.cancel()
    }

    @Test
    fun `a mix where no seed gives a radio queues nothing`() = runTest {
        val rig = Rig(this, FakeYouTubeMusicCatalogue())
        val radio = MusicRadio(perSeed(emptyMap()), rig.queue, rig.work, variety = { RadioVariety.FAMILIAR })

        assertEquals(false, radio.startMix(listOf("x" to "Ex", "y" to "Why")))
        assertTrue(rig.queue.state.value.entries.isEmpty())
        rig.work.cancel()
    }
}

package com.dewijones92.totum.music

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.radio.RadioVariety
import com.dewijones92.totum.data.radio.RecentlyHeard
import com.dewijones92.totum.data.radio.SongPlay
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.innertube.music.MusicResult
import com.dewijones92.totum.innertube.music.MusicSong
import com.dewijones92.totum.innertube.music.RadioBatch
import com.dewijones92.totum.innertube.music.RadioChips
import com.dewijones92.totum.innertube.music.RadioMood
import com.dewijones92.totum.innertube.music.RadioSeed
import com.dewijones92.totum.innertube.music.YouTubeMusicCatalogue
import com.dewijones92.totum.innertube.music.fake.FakeYouTubeMusicCatalogue
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.QueueDestination
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
class MusicRadioVarietyTest {

    private val now = 1_700_000_000_000L
    private val seed = RadioSeed.forSong("seed")
    private val discover = RadioSeed("seed", "PL-discover", "d")
    private val deepCuts = RadioSeed("seed", "PL-deep", "c")
    private val sleep = RadioMood("Sleep", RadioSeed("seed", "PL-sleep", "s"))
    private val chips = RadioChips(all = seed, discover = discover, deepCuts = deepCuts, moods = listOf(sleep))

    private fun song(id: String, artist: String = "artist of $id") = MusicSong(
        videoId = id,
        title = "song $id",
        artist = artist,
        album = null,
        durationSeconds = 180,
        thumbnailUrl = null,
        watchUrl = HttpUrl.of("https://www.youtube.com/watch?v=$id"),
    )

    private fun songs(prefix: String, count: Int) = (1..count).map { song("$prefix$it") }

    private fun page(songs: List<MusicSong>, next: Int?, chips: RadioChips = RadioChips.NONE) =
        RadioBatch(songs, next?.let { "page-$it" }, chips)

    private class Stations(
        private val pages: Map<RadioSeed, List<RadioBatch>>,
    ) : YouTubeMusicCatalogue by FakeYouTubeMusicCatalogue() {
        val asked = mutableListOf<Pair<RadioSeed, String?>>()

        override suspend fun radio(seed: RadioSeed, continuation: String?): MusicResult<RadioBatch> {
            asked += seed to continuation
            val at = continuation?.removePrefix("page-")?.toInt() ?: 0
            return pages[seed]?.getOrNull(at)?.let { MusicResult.Success(it) }
                ?: MusicResult.Failure("YouTube did not answer")
        }
    }

    private fun station(prefix: String, count: Int, chips: RadioChips = RadioChips.NONE, pages: Int = 4) =
        (0 until pages).map { at ->
            page(songs("$prefix$at-", count), next = at + 1, chips = if (at == 0) chips else RadioChips.NONE)
        }

    private fun everyStation(count: Int = 6) = Stations(
        mapOf(
            seed to station("all", count, chips),
            discover to station("dis", count),
            deepCuts to station("deep", count),
            sleep.seed to station("sleep", count),
        ),
    )

    private inner class Rig(
        scope: TestScope,
        private val catalogue: YouTubeMusicCatalogue,
        var dial: RadioVariety = RadioVariety.BALANCED,
        private val file: File? = null,
    ) {
        val work = CoroutineScope(scope.coroutineContext + SupervisorJob())
        private val controller = FakePlaybackController()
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
        val operations = Operations()
        val ended = mutableListOf<OperationEnd>()
        var heard = RecentlyHeard.NOTHING
        val radio = anotherRadio()

        init {
            work.launch(Dispatchers.Unconfined) { operations.ended.collect { ended += it.end } }
        }

        fun anotherRadio() = MusicRadio(
            catalogue,
            queue,
            work,
            file = file,
            operations = operations,
            variety = { dial },
            heard = { heard },
            random = Random(3),
            clock = { now },
        )

        fun ids(): List<String> = queue.state.value.entries.map { it.item.item.id.value }

        fun playLast() = queue.jumpTo(queue.state.value.entries.lastIndex)
    }

    private fun savedRadio() = kotlin.io.path.createTempFile("radio", ".txt").toFile().apply {
        delete()
        deleteOnExit()
    }

    private suspend fun TestScope.sharedByTwoStarts(dial: RadioVariety): Int {
        val artist = RadioSeed(null, "RDEM-artist", null)
        val same = songs("all", 36) + (1..14).map { song("own$it", "Seed Singer") }
        val catalogue = Stations(
            mapOf(
                artist to listOf(page(same, next = null, chips)),
                discover to station("dis", 24),
                deepCuts to station("deep", 24),
            ),
        )
        val rig = Rig(this, catalogue, dial)
        rig.radio.start(artist, "Seed Singer")
        advanceUntilIdle()
        val first = rig.ids().take(20)
        rig.heard = RecentlyHeard(first.associateWith { SongPlay(now - 1_000, skipped = false) })
        rig.queue.clear()
        advanceUntilIdle()

        rig.radio.start(artist, "Seed Singer")
        advanceUntilIdle()

        val second = rig.ids().take(20)
        assertEquals(20, first.size)
        assertEquals(20, second.size)
        rig.work.cancel()
        return second.count { it in first }
    }

    @Test
    fun `the same artist's radio started twice shares few songs once the first lot has been heard`() = runTest {
        val familiar = sharedByTwoStarts(RadioVariety.FAMILIAR)
        val balanced = sharedByTwoStarts(RadioVariety.BALANCED)

        assertTrue("familiar, the radio from before, shared only $familiar of 20", familiar >= 19)
        assertTrue("$balanced of the 20 songs were the same again", balanced <= 3)
    }

    @Test
    fun `balanced asks once more at the start and opens with its seed song`() = runTest {
        val opening = listOf(song("seed", "Seed Singer")) + songs("all", 9)
        val catalogue = Stations(
            mapOf(
                seed to listOf(page(opening, 1, chips)),
                discover to station("dis", 8),
                deepCuts to station("deep", 8),
            ),
        )
        val rig = Rig(this, catalogue)

        rig.radio.start(seed, "Feeling Gold")
        advanceUntilIdle()

        assertEquals("seed", rig.ids().first())
        assertEquals(2, catalogue.asked.size)
        assertEquals(seed to null, catalogue.asked.first())
        assertTrue("${catalogue.asked}", catalogue.asked.last().first in setOf(discover, deepCuts))
        assertTrue("${rig.ids()}", rig.ids().any { it.startsWith("dis") || it.startsWith("deep") })
        assertTrue("${rig.ids()}", rig.ids().any { it.startsWith("all") })
        rig.work.cancel()
    }

    private suspend fun TestScope.openersOfThreeStarts(from: RadioSeed): List<String> {
        val opening = listOf(song("seed", "Seed Singer")) + songs("all", 30) +
            (1..6).map { song("own$it", "Seed Singer") }
        val rig = Rig(this, Stations(mapOf(from to listOf(page(opening, next = null)))))
        val plays = mutableMapOf<String, SongPlay>()
        val openers = (1..3).map {
            rig.radio.start(from, "Seed Singer")
            advanceUntilIdle()
            val opener = rig.ids().first()
            plays[opener] = SongPlay(now - 1_000, skipped = false)
            rig.heard = RecentlyHeard(plays.toMap())
            rig.queue.clear()
            advanceUntilIdle()
            opener
        }
        rig.work.cancel()
        return openers
    }

    @Test
    fun `an artist's radio opens with another of their songs each time once the last opener was heard`() = runTest {
        val openers = openersOfThreeStarts(RadioSeed("seed", "RDEM-artist", "p"))

        assertEquals("$openers", 3, openers.distinct().size)
        assertTrue("$openers", openers.all { it == "seed" || it.startsWith("own") })
    }

    @Test
    fun `a song's own radio opens with that song every time, however lately it was heard`() = runTest {
        assertEquals(listOf("seed", "seed", "seed"), openersOfThreeStarts(seed))
    }

    @Test
    fun `familiar asks once and keeps YouTube's order, whatever was heard`() = runTest {
        val catalogue = everyStation(count = 8)
        val rig = Rig(this, catalogue, RadioVariety.FAMILIAR)
        rig.heard = RecentlyHeard(mapOf("all0-1" to SongPlay(now, skipped = true)))

        rig.radio.start(seed, "Feeling Gold")
        advanceUntilIdle()

        assertEquals(songs("all0-", 8).map { it.videoId }, rig.ids())
        assertEquals(listOf(seed to null), catalogue.asked)
        rig.work.cancel()
    }

    @Test
    fun `top-ups go round the sources one request at a time, each carrying on from its own place`() = runTest {
        val catalogue = everyStation()
        val rig = Rig(this, catalogue)
        rig.radio.start(seed, "Feeling Gold")
        advanceUntilIdle()

        repeat(4) { round ->
            rig.playLast()
            advanceUntilIdle()
            assertEquals("after top-up ${round + 1}", 3 + round, catalogue.asked.size)
        }

        val pages = catalogue.asked.groupBy({ it.first }, { it.second })
        assertEquals(listOf(null, "page-1", "page-2"), pages[seed])
        assertEquals(setOf(listOf(null), listOf(null, "page-1")), setOf(pages[discover], pages[deepCuts]))
        rig.work.cancel()
    }

    @Test
    fun `a second source that fails leaves the station with its first`() = runTest {
        val catalogue = Stations(mapOf(seed to station("all", 8, chips)))
        val rig = Rig(this, catalogue)

        val started = rig.radio.start(seed, "Feeling Gold")
        advanceUntilIdle()

        assertTrue(started)
        assertEquals(songs("all0-", 8).map { it.videoId }.toSet(), rig.ids().toSet())
        assertEquals(2, catalogue.asked.size)
        rig.work.cancel()
    }

    @Test
    fun `with no chips on offer a later top-up starts again from a song further out`() = runTest {
        val catalogue = Stations(mapOf(seed to station("all", 8)))
        val rig = Rig(this, catalogue)
        rig.radio.start(seed, "Feeling Gold")
        advanceUntilIdle()
        assertEquals("one request, as there is no second source", 1, catalogue.asked.size)

        rig.playLast()
        advanceUntilIdle()
        val queued = rig.ids()
        rig.playLast()
        advanceUntilIdle()

        assertEquals(seed to "page-1", catalogue.asked[1])
        val (furtherOut, token) = catalogue.asked[2]
        assertNull(token)
        assertTrue("$furtherOut in $queued", queued.any { RadioSeed.forSong(it) == furtherOut })
        rig.work.cancel()
    }

    @Test
    fun `a turn of repeats when the plain radio has run out still carries on from the last song`() = runTest {
        val catalogue = object : YouTubeMusicCatalogue by FakeYouTubeMusicCatalogue() {
            var songRadios = 0

            override suspend fun radio(seed: RadioSeed, continuation: String?): MusicResult<RadioBatch> =
                MusicResult.Success(
                    when {
                        seed != this@MusicRadioVarietyTest.seed ->
                            page(songs(if (songRadios++ == 0) "all" else "new", 8), next = null)
                        continuation == null -> page(songs("all", 8), next = 1)
                        else -> page(songs("more", 8), next = null)
                    },
                )
        }
        val rig = Rig(this, catalogue)
        rig.radio.start(seed, "Feeling Gold")
        advanceUntilIdle()
        rig.playLast()
        advanceUntilIdle()

        rig.playLast()
        advanceUntilIdle()

        assertEquals(2, catalogue.songRadios)
        assertEquals(songs("new", 8).map { it.videoId }.toSet(), rig.ids().takeLast(8).toSet())
        rig.work.cancel()
    }

    @Test
    fun `re-tuning to a mood swaps the songs ahead, keeps the one playing, and tops up from the mood`() = runTest {
        val catalogue = everyStation()
        val rig = Rig(this, catalogue)
        rig.radio.start(seed, "Feeling Gold")
        advanceUntilIdle()
        rig.queue.jumpTo(1)
        advanceUntilIdle()
        val played = rig.ids().take(2)

        val changed = rig.radio.retune("Sleep")
        advanceUntilIdle()

        assertTrue(changed)
        assertEquals(played, rig.ids().take(2))
        assertEquals(1, rig.queue.state.value.currentIndex)
        assertEquals(songs("sleep0-", 6).map { it.videoId }.toSet(), rig.ids().drop(2).toSet())
        assertEquals("Sleep", rig.radio.tuning.value?.mood)
        assertEquals(OperationEnd.Done(6), rig.ended.single())

        rig.playLast()
        advanceUntilIdle()
        assertEquals(sleep.seed to "page-1", catalogue.asked.last())
        rig.work.cancel()
    }

    private fun version(id: String, title: String) = song(id, "Shamira & Barney Boy").copy(title = title)

    private fun versionsLater() = Stations(
        mapOf(
            seed to listOf(
                page(listOf(version("seed", "Dao Dao")) + songs("all", 5), next = 1, chips),
                page(listOf(version("video", "Dao Dao (Official Video)")) + songs("more", 5), next = 2),
            ),
            discover to listOf(page(listOf(version("live", "Dao Dao (Live)")) + songs("dis", 5), next = null)),
            deepCuts to listOf(page(listOf(version("slow", "Dao Dao (Slowed)")) + songs("deep", 5), next = null)),
            sleep.seed to listOf(page(listOf(version("mono", "Dao Dao - Mono")) + songs("sleep", 5), next = null)),
        ),
    )

    @Test
    fun `another version of a song the station has had stays out of its top-ups, after a restart too`() = runTest {
        val file = savedRadio()
        val catalogue = versionsLater()
        val rig = Rig(this, catalogue, file = file)
        rig.radio.start(seed, "Dao Dao")
        advanceUntilIdle()
        assertTrue(file.readText(), "shamira|dao dao" in file.readText())
        rig.anotherRadio()
        advanceUntilIdle()

        rig.playLast()
        advanceUntilIdle()

        assertTrue("it topped up: ${catalogue.asked}", catalogue.asked.size > 2)
        assertEquals(listOf("seed"), rig.ids().filter { it in setOf("seed", "video", "live", "slow") })
        rig.work.cancel()
    }

    @Test
    fun `another version of the song playing stays out of a re-tune`() = runTest {
        val rig = Rig(this, versionsLater())
        rig.radio.start(seed, "Dao Dao")
        advanceUntilIdle()

        assertTrue(rig.radio.retune("Sleep"))
        advanceUntilIdle()

        assertEquals("seed", rig.ids().first())
        assertEquals(songs("sleep", 5).map { it.videoId }.toSet(), rig.ids().drop(1).toSet())
        rig.work.cancel()
    }

    @Test
    fun `any mood takes the station back to its own sources`() = runTest {
        val catalogue = everyStation()
        val rig = Rig(this, catalogue)
        rig.radio.start(seed, "Feeling Gold")
        advanceUntilIdle()
        rig.radio.retune("Sleep")
        advanceUntilIdle()

        rig.radio.retune(null)
        advanceUntilIdle()

        assertNull(rig.radio.tuning.value?.mood)
        assertEquals(listOf("Sleep"), rig.radio.tuning.value?.moods)
        assertTrue("${rig.ids()}", rig.ids().drop(1).none { it.startsWith("sleep") })
        rig.work.cancel()
    }

    @Test
    fun `a re-tune that YouTube does not answer removes nothing`() = runTest {
        val catalogue = Stations(mapOf(seed to station("all", 8, chips)))
        val rig = Rig(this, catalogue)
        rig.radio.start(seed, "Feeling Gold")
        advanceUntilIdle()
        val before = rig.ids()

        val changed = rig.radio.retune("Sleep")
        advanceUntilIdle()

        assertFalse(changed)
        assertEquals(before, rig.ids())
        assertNull(rig.radio.tuning.value?.mood)
        assertTrue("ended as ${rig.ended}", rig.ended.single() is OperationEnd.Failed)
        rig.work.cancel()
    }

    @Test
    fun `a re-tune counts only songs that are not already in the queue`() = runTest {
        val rig = Rig(this, everyStation())
        rig.radio.start(seed, "Feeling Gold")
        advanceUntilIdle()
        val source = MusicSources.radio("another-list")
        songs("sleep0-", 2).forEach { rig.queue.enqueue(it.toPlayable(source)) }

        rig.radio.retune("Sleep")
        advanceUntilIdle()

        assertEquals(OperationEnd.Done(4), rig.ended.single())
        rig.work.cancel()
    }

    @Test
    fun `a re-tune that finds only songs already in the queue changes nothing and says so`() = runTest {
        val rig = Rig(this, everyStation())
        rig.radio.start(seed, "Feeling Gold")
        advanceUntilIdle()
        val source = MusicSources.radio("another-list")
        songs("sleep0-", 6).forEach { rig.queue.enqueue(it.toPlayable(source)) }
        val before = rig.ids()

        val changed = rig.radio.retune("Sleep")
        advanceUntilIdle()

        assertFalse(changed)
        assertEquals(before, rig.ids())
        assertNull(rig.radio.tuning.value?.mood)
        assertTrue("ended as ${rig.ended}", rig.ended.single() is OperationEnd.NothingBecause)
        rig.work.cancel()
    }

    @Test
    fun `a re-tune while playing on another device says only this phone's queue changed`() = runTest {
        val rig = Rig(this, everyStation())
        rig.radio.start(seed, "Feeling Gold")
        advanceUntilIdle()
        rig.queue.destination = object : QueueDestination {
            override fun take(items: List<PlayableItem>, mode: QueueMode, group: QueueGroup?, startAt: MediaItemId?) =
                false

            override fun elsewhere() = "Living room TV"
        }

        rig.radio.retune("Sleep")
        advanceUntilIdle()

        val note = (rig.ended.single() as OperationEnd.Done).note.orEmpty()
        assertTrue(note, "Living room TV" in note)
        rig.work.cancel()
    }

    @Test
    fun `with no radio live a re-tune says so`() = runTest {
        val rig = Rig(this, everyStation())
        advanceUntilIdle()

        assertFalse(rig.radio.retune(null))
        advanceUntilIdle()

        assertEquals(OperationEnd.NothingBecause("no radio is live"), rig.ended.single())
        rig.work.cancel()
    }

    @Test
    fun `the mood and the moods on offer come back after a restart`() = runTest {
        val rig = Rig(this, everyStation(), file = savedRadio())
        rig.radio.start(seed, "Feeling Gold")
        advanceUntilIdle()
        rig.radio.retune("Sleep")
        advanceUntilIdle()

        val again = rig.anotherRadio()
        advanceUntilIdle()

        assertEquals(rig.radio.tuning.value, again.tuning.value)
        assertEquals("Sleep", again.tuning.value?.mood)
        rig.work.cancel()
    }

    @Test
    fun `a station saved by an older build, or with a mood that cannot be read, still comes back`() = runTest {
        val file = savedRadio()
        val rig = Rig(this, everyStation(), file = file)
        rig.radio.start(seed, "Feeling Gold")
        advanceUntilIdle()
        val saved = file.readText().split("\n")

        file.writeText(saved.take(LINES_BEFORE_MOODS).joinToString("\n"))
        val older = rig.anotherRadio()
        advanceUntilIdle()
        assertEquals("radio:RDAMVMseed", older.activeGroupId)
        assertEquals(emptyList<String>(), older.tuning.value?.moods)
        assertTrue(older.describe(), "continuation=yes" in older.describe())

        file.writeText(saved.mapIndexed { i, line -> if (i == MOOD_LINE) "nonsense" else line }.joinToString("\n"))
        val damaged = rig.anotherRadio()
        advanceUntilIdle()
        assertEquals("radio:RDAMVMseed", damaged.activeGroupId)
        assertNull(damaged.tuning.value?.mood)
        assertEquals(listOf("Sleep"), damaged.tuning.value?.moods)
        rig.work.cancel()
    }

    @Test
    fun `a mix opens with the songs chosen for it and asks nothing more at the start`() = runTest {
        val x = RadioSeed.forSong("x")
        val y = RadioSeed.forSong("y")
        val catalogue = Stations(
            mapOf(
                x to listOf(page(listOf(song("x")) + songs("ex", 8), 1, chips)),
                y to listOf(page(listOf(song("y")) + songs("why", 8), 1, chips)),
            ),
        )
        val rig = Rig(this, catalogue, RadioVariety.ADVENTUROUS)
        rig.heard = RecentlyHeard(mapOf("x" to SongPlay(now, skipped = false)))

        rig.radio.startMix(listOf("x" to "Ex", "y" to "Why"))
        advanceUntilIdle()

        assertEquals(listOf("x", "y"), rig.ids().take(2))
        assertEquals(18, rig.ids().size)
        assertEquals(listOf(x to null, y to null), catalogue.asked)
        rig.work.cancel()
    }

    private companion object {
        const val LINES_BEFORE_MOODS = 11
        const val MOOD_LINE = 15
    }
}

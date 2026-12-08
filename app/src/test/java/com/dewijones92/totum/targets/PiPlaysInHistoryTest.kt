package com.dewijones92.totum.targets

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.history.KnownItems
import com.dewijones92.totum.data.history.PlayedOn
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomePiCall
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.home.TargetsClient
import com.dewijones92.totum.data.targets.InMemoryPlayCursor
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetPlayBegan
import com.dewijones92.totum.data.targets.TargetPlayJournal
import com.dewijones92.totum.data.targets.TargetPlaysAnswer
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

@OptIn(ExperimentalCoroutinesApi::class)
class PiPlaysInHistoryTest {

    private val tvTarget = Target("lg-tv", "LG TV", TargetKind.TV)
    private val tvLabel = "📺 LG TV"
    private val hour = 3_600_000L

    private fun film(id: String) = PlayableItem(
        MediaItem(MediaItemId(id), SourceId("feed"), "Film $id", publishedAt = null, duration = null),
        PlayHandle.Podcast(audioUrl = HttpUrl.of("https://example.com/$id.mp3")),
    )

    private fun playingOnTv(id: String) =
        TargetState(tvTarget, entries = listOf(TargetEntry(film(id).toBackup())), at = 0, playing = true)

    private var now = 100_000_000L

    private inner class FakePi(var offersLog: Boolean = true) : TargetsApi {
        var journal = TargetPlayJournal("epoch-1", firstSeq = 1, held = emptyList(), clock = { now })
        var listed: List<TargetState> = listOf(TargetState(tvTarget))
        var playsFail: HomeAnswer.No? = null
        var plays = 0

        fun beganOnTv(id: String) = journal.append(listOf(TargetPlayBegan(tvTarget, film(id))))

        override suspend fun targets() = HomeAnswer.Ok(TargetsAnswer(listed))

        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> {
            val state = TargetState(
                tvTarget,
                entries = request.items.map { TargetEntry(it) },
                at = 0,
                playing = true,
            )
            if (offersLog) beganOnTv(request.items.first().itemId)
            listed = listOf(state)
            return HomeAnswer.Ok(state)
        }

        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> =
            HomeAnswer.Ok(TargetState(tvTarget))

        override suspend fun plays(after: Long?): HomeAnswer<TargetPlaysAnswer> {
            plays++
            playsFail?.let { return it }
            if (!offersLog) return HomeAnswer.No(HomePiCall.NEEDS_UPDATING, TargetsClient.NOT_FOUND)
            return HomeAnswer.Ok(journal.answer(after))
        }
    }

    private val scope = TestScope(UnconfinedTestDispatcher())
    private val cursor = InMemoryPlayCursor()
    private val history = InMemoryPlayHistoryStore(clock = { now })
    private val recordedCalls = mutableListOf<Pair<String, PlayedOn>>()
    private val phoneDevice = PlayedOn("phone", "📱 This phone")

    private val phoneKnows = mutableMapOf<String, PlayableItem>()

    private fun phone(pi: TargetsApi, cursors: InMemoryPlayCursor = cursor) = TargetsRepository(
        pi,
        { Requester("me", "My phone") },
        InMemoryTargetColours(),
        scope,
        nowMs = { now },
        playLog = { item, on, atMs ->
            recordedCalls += item.item.id.value to on
            history.record(item, on, atMs)
        },
        playCursor = cursors,
        known = KnownItems { id -> phoneKnows[id.value] },
    )

    private suspend fun historyEntry(id: String) = history.observe().first().first { it.item.id.value == id }

    private fun knownToThePhone(id: String) = film(id).let {
        it.copy(
            item = it.item.copy(
                title = "What the phone knows about $id",
                duration = 90.minutes,
                author = "The phone's feed",
                thumbnailUrl = HttpUrl.of("https://example.com/$id.jpg"),
            ),
        )
    }

    private suspend fun historyIds() = history.observe().first().map { it.item.id.value }

    private suspend fun deviceOf(id: String) = history.observePlayedOn().first()[id]

    private fun later(ms: Long = 5_000) {
        now += ms
    }

    @Test
    fun `a TV play begun while the phone was not reading shows in History with the TV's name once it reads`() =
        runTest {
            val pi = FakePi()
            val repository = phone(pi)
            repository.refresh("the app opened")
            pi.beganOnTv("late-film")
            later()

            repository.refresh("watching")

            assertEquals(listOf("late-film"), historyIds())
            assertEquals(PlayedOn("lg-tv", tvLabel), deviceOf("late-film"))
        }

    @Test
    fun `a TV play begun 2 hours ago and collected now sits at its begin time, not at the top`() = runTest {
        val pi = FakePi()
        val repository = phone(pi)
        repository.refresh("the app opened")
        pi.beganOnTv("tv-film")
        later(hour)
        history.record(film("phone-film"), phoneDevice)
        later(hour)

        repository.refresh("watching")

        assertEquals(listOf("phone-film", "tv-film"), historyIds())
        assertEquals(PlayedOn("lg-tv", tvLabel), deviceOf("tv-film"))
    }

    @Test
    fun `a newer phone play of the same item is not displaced by the older TV play`() = runTest {
        val pi = FakePi()
        val repository = phone(pi)
        repository.refresh("the app opened")
        pi.beganOnTv("shared")
        later(hour / 2)
        history.record(film("between"), phoneDevice)
        later(hour / 2)
        history.record(film("shared"), phoneDevice)
        later(hour)

        repository.refresh("watching")

        assertEquals(listOf("shared", "between"), historyIds())
        assertEquals(phoneDevice, deviceOf("shared"))
    }

    @Test
    fun `the same play read again is recorded once`() = runTest {
        val pi = FakePi()
        val repository = phone(pi)
        repository.refresh("the app opened")
        pi.beganOnTv("film")

        later()
        repository.refresh("watching")
        later()
        repository.refresh("watching")
        later()
        repository.refresh("watching")

        assertEquals(1, recordedCalls.size)
    }

    @Test
    fun `with the Pi's log offered the whole read does not record the same play a second time`() = runTest {
        val pi = FakePi()
        val repository = phone(pi)
        repository.refresh("the app opened")
        pi.beganOnTv("film")
        pi.listed = listOf(playingOnTv("film"))

        later()
        repository.refresh("watching")

        assertEquals(listOf("film" to PlayedOn("lg-tv", tvLabel)), recordedCalls)
    }

    @Test
    fun `plays the Pi logged before the phone first met it are not back-filled`() = runTest {
        val pi = FakePi()
        pi.beganOnTv("old-1")
        pi.beganOnTv("old-2")
        val repository = phone(pi)

        repository.refresh("the app opened")

        assertTrue(recordedCalls.isEmpty())
        assertEquals(2L, cursor.load()?.seq)
        pi.beganOnTv("new")
        later()
        repository.refresh("watching")
        assertEquals(listOf("new"), recordedCalls.map { it.first })
    }

    @Test
    fun `a play sent from the phone is recorded once, through the Pi's log`() = runTest {
        val pi = FakePi()
        val repository = phone(pi)
        repository.refresh("the app opened")
        later()

        repository.queue("lg-tv", TargetQueueRequest(listOf(film("sent").toBackup()), QueueMode.REPLACE))

        assertEquals(listOf("sent" to PlayedOn("lg-tv", tvLabel)), recordedCalls)
    }

    @Test
    fun `restarting the app keeps its place in the log so nothing is recorded twice`() = runTest {
        val pi = FakePi()
        phone(pi).refresh("the app opened")
        pi.beganOnTv("film")
        later()
        phone(pi).refresh("the app opened")
        later()

        phone(pi).refresh("the app opened again")

        assertEquals(listOf("film"), recordedCalls.map { it.first })
    }

    @Test
    fun `an older Pi with no log still gets its plays recorded from what the phone reads`() = runTest {
        val pi = FakePi(offersLog = false)
        val repository = phone(pi)
        repository.refresh("the app opened")

        pi.listed = listOf(playingOnTv("film"))
        later()
        repository.refresh("watching")

        assertEquals(listOf("film" to PlayedOn("lg-tv", tvLabel)), recordedCalls)
        assertEquals(PlayedOn("lg-tv", tvLabel), deviceOf("film"))
    }

    @Test
    fun `an older Pi is not recorded twice either`() = runTest {
        val pi = FakePi(offersLog = false)
        val repository = phone(pi)
        repository.refresh("the app opened")
        pi.listed = listOf(playingOnTv("film"))

        later()
        repository.refresh("watching")
        later()
        repository.refresh("watching")

        assertEquals(1, recordedCalls.size)
    }

    @Test
    fun `while the log cannot be read and its mode is unknown the phone still records what it sees`() = runTest {
        val pi = FakePi()
        pi.playsFail = HomeAnswer.No("could not reach the home server", 502)
        val repository = phone(pi)
        repository.refresh("the app opened")

        pi.listed = listOf(playingOnTv("film"))
        later()
        repository.refresh("watching")

        assertEquals(listOf("film"), recordedCalls.map { it.first })
    }

    @Test
    fun `a Pi that is updated later switches the phone to its log without doubling what it saw`() = runTest {
        val pi = FakePi(offersLog = false)
        val repository = phone(pi)
        repository.refresh("the app opened")
        pi.listed = listOf(playingOnTv("first"))
        later()
        repository.refresh("watching")

        pi.offersLog = true
        pi.beganOnTv("first")
        later()
        repository.refresh("watching")
        pi.beganOnTv("second")
        pi.listed = listOf(playingOnTv("second"))
        later()
        repository.refresh("watching")

        assertEquals(listOf("first", "second"), recordedCalls.map { it.first })
    }

    @Test
    fun `a Pi play of an item the phone knows is recorded with the phone's title, thumbnail, author and length`() =
        runTest {
            val pi = FakePi()
            val repository = phone(pi)
            repository.refresh("the app opened")
            phoneKnows["known-film"] = knownToThePhone("known-film")
            pi.beganOnTv("known-film")
            later()

            repository.refresh("watching")

            val recorded = historyEntry("known-film").item
            assertEquals("What the phone knows about known-film", recorded.title)
            assertEquals(HttpUrl.of("https://example.com/known-film.jpg"), recorded.thumbnailUrl)
            assertEquals("The phone's feed", recorded.author)
            assertEquals(90.minutes, recorded.duration)
            assertEquals(PlayedOn("lg-tv", tvLabel), deviceOf("known-film"))
        }

    @Test
    fun `a Pi play of an item the phone does not know is recorded as the Pi sent it`() = runTest {
        val pi = FakePi()
        val repository = phone(pi)
        repository.refresh("the app opened")
        pi.beganOnTv("strange-film")
        later()

        repository.refresh("watching")

        val recorded = historyEntry("strange-film")
        assertEquals(film("strange-film"), recorded)
    }

    @Test
    fun `an item sent to the TV from the phone is recorded with the phone's facts by the recorder too`() = runTest {
        val pi = FakePi(offersLog = false)
        val repository = phone(pi)
        repository.refresh("the app opened")
        phoneKnows["sent-film"] = knownToThePhone("sent-film")
        pi.listed = listOf(playingOnTv("sent-film"))
        later()

        repository.refresh("watching")

        assertEquals("What the phone knows about sent-film", historyEntry("sent-film").item.title)
    }

    @Test
    fun `a Pi whose log was lost and started again is read from its start`() = runTest {
        val pi = FakePi()
        val repository = phone(pi)
        pi.beganOnTv("a")
        repository.refresh("the app opened")
        pi.journal = TargetPlayJournal("epoch-2", firstSeq = 1, held = emptyList(), clock = { now })
        pi.beganOnTv("b")
        later()

        repository.refresh("watching")

        assertEquals(listOf("b"), recordedCalls.map { it.first })
    }
}

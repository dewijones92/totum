package com.dewijones92.totum.targets

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.targets.Begun
import com.dewijones92.totum.data.targets.DevicePlace
import com.dewijones92.totum.data.targets.DevicePlacesAnswer
import com.dewijones92.totum.data.targets.DevicePlacesAsk
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetPlaysAnswer
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlacesThroughTheRepositoryTest {

    private val bar = Target("bar", "Bar", TargetKind.SPEAKER)
    private val hour = 3_600_000L
    private var now = 1_700_000_000_000L

    private inner class FakePi(private val sendsPlaces: Boolean = true) : TargetsApi {
        val asked = mutableListOf<DevicePlacesAsk?>()
        val requests = mutableListOf<TargetQueueRequest>()
        var place: DevicePlace? = null
        var takesQueues = true
        var loses: HomeAnswer.No? = null

        override suspend fun targets() = HomeAnswer.Ok(TargetsAnswer(listOf(TargetState(bar))))

        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> {
            requests += request
            return loses ?: if (takesQueues) {
                HomeAnswer.Ok(TargetState(bar, entries = request.items.map { TargetEntry(it) }, at = 0, playing = true))
            } else {
                HomeAnswer.No("no", 422)
            }
        }

        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> =
            HomeAnswer.Ok(TargetState(bar))

        override suspend fun plays(after: Long?): HomeAnswer<TargetPlaysAnswer> =
            HomeAnswer.Ok(TargetPlaysAnswer("plays", 0))

        override suspend fun playsAndPlaces(
            after: Long?,
            places: DevicePlacesAsk?,
        ): HomeAnswer<TargetPlaysAnswer> {
            asked += places
            val held = place
            val answer = DevicePlacesAnswer("e", held?.seq ?: 0, now, listOfNotNull(held))
            return HomeAnswer.Ok(TargetPlaysAnswer("plays", 0, places = answer.takeIf { sendsPlaces }))
        }
    }

    private val scope = TestScope(UnconfinedTestDispatcher())
    private val rows = RowsInMemory { now }
    private var book = PlaceBook()
    private val places = PlacesFromDevices(rows, { null }, keep = { book = it }, clock = { now })

    private fun phone(pi: TargetsApi, places: PlacesFromDevices = this.places) = TargetsRepository(
        pi,
        { Requester("me", "My phone") },
        InMemoryTargetColours(),
        scope,
        nowMs = { now },
        places = places,
        placesToSend = PlacesToSend(places, { false }) { emptyMap() },
    )

    private fun playable(id: String) = PlayableItem(
        MediaItem(MediaItemId(id), SourceId("feed"), "Episode", publishedAt = null, duration = null),
        PlayHandle.Podcast(),
    )

    private fun episode(id: String): BackupItem = playable(id).toBackup()

    private val episode = episode("a")

    private suspend fun TargetsRepository.read() {
        now += 5_000
        refresh("a test")
    }

    private suspend fun reached() = rows.resumePositionMs(MediaItemId("a"))

    @Test
    fun `an item sent to a device brings its place back at the next read`() = runTest {
        val pi = FakePi()
        val phone = phone(pi)
        phone.read()
        rows.put("a", PlayState.InProgress(720_000, hour))
        phone.queue("bar", TargetQueueRequest(listOf(episode), QueueMode.REPLACE))
        pi.place = DevicePlace(1, "a", "🔈 Bar", 2_400_000, hour, atMs = now)

        phone.read()

        assertEquals(2_400_000L, reached())
        assertTrue(pi.asked.all { it?.phoneId == "me" })
        phone.read()
        assertEquals("the last number is asked after", 1L, pi.asked.last()?.after)
    }

    @Test
    fun `a send the Pi refused changes nothing in the book`() = runTest {
        val pi = FakePi().apply { takesQueues = false }
        rows.put("a", PlayState.InProgress(720_000, hour))

        phone(pi).queue("bar", TargetQueueRequest(listOf(episode), QueueMode.REPLACE))
        assertEquals(emptyMap<String, NotedPlace>(), book.sentWith)

        pi.takesQueues = true
        phone(pi).queue("bar", TargetQueueRequest(listOf(episode), QueueMode.REPLACE))
        assertEquals(mapOf("a" to NotedPlace(720_000, hour, begun = Begun.CHOSEN)), book.sentWith)
    }

    @Test
    fun `a half-heard second item that the device begins at its start keeps the phone's place`() = runTest {
        val pi = FakePi()
        val phone = phone(pi)
        phone.read()
        rows.put("a", PlayState.InProgress(720_000, hour))
        rows.put("b", PlayState.InProgress(1_800_000, hour))
        val queue = listOf(episode("a"), episode("b"))
        phone.queue("bar", TargetQueueRequest(queue, QueueMode.REPLACE, startAtMs = 720_000, startItemId = "a"))
        pi.place = DevicePlace(1, "b", "🔈 Bar", 10_000, hour, atMs = now)
        phone.read()
        assertEquals(1_800_000L, rows.resumePositionMs(MediaItemId("b")))
        assertEquals("not lost", 10_000L, places.others.value["b"]?.positionMs)

        pi.place = DevicePlace(2, "a", "🔈 Bar", 600_000, hour, atMs = now)
        phone.read()

        assertEquals("a was told its place, so a step back is meant", 600_000L, reached())
    }

    @Test
    fun `a play, an add and a play next each bring the places of half-heard items along`() = runTest {
        val pi = FakePi()
        val phone = phone(pi)
        phone.read()
        phone.select("bar")
        rows.put("b", PlayState.InProgress(720_000, hour))

        listOf(QueueMode.REPLACE, QueueMode.PLAY, QueueMode.END, QueueMode.NEXT).forEach { mode ->
            assertTrue("$mode", phone.take(listOf(playable("a"), playable("b")), mode, null, null))
            assertEquals("$mode", mode to mapOf("b" to 720_000L), pi.requests.last().let { it.mode to it.places })
        }
    }

    @Test
    fun `items finished since the last send tell the device so once, the first one and a later one`() = runTest {
        val pi = FakePi()
        val phone = phone(pi)
        phone.read()
        phone.select("bar")
        rows.put("b", PlayState.InProgress(720_000, hour))
        val sent = mutableListOf<Map<String, Long>?>()
        fun send() {
            assertTrue(phone.take(listOf(playable("a"), playable("b")), QueueMode.REPLACE, null, null))
            sent += pi.requests.last().places
        }

        send()
        rows.put("a", PlayState.Played)
        rows.put("b", PlayState.Played)
        send()
        send()

        assertEquals(listOf(mapOf("b" to 720_000L), mapOf("a" to 0L, "b" to 0L), emptyMap()), sent)
    }

    @Test
    fun `a play that is a treat says that nothing has a place, and a row moved on the device says nothing`() =
        runTest {
            val pi = FakePi()
            val phone = phone(pi)
            phone.read()
            rows.put("a", PlayState.InProgress(720_000, hour))

            phone.playOnly("bar", listOf(playable("a")), null, "a test")
            assertEquals(emptyMap<String, Long>(), pi.requests.last().places)

            phone.playNextOn("bar", TargetEntry(episode("a")))
            assertEquals(QueueMode.NEXT, pi.requests.last().mode)
            assertNull("the device keeps what it has", pi.requests.last().places)
        }

    @Test
    fun `a later item the device began at the phone's place comes back, also wound back`() = runTest {
        val pi = FakePi()
        val phone = phone(pi)
        phone.read()
        phone.select("bar")
        rows.put("b", PlayState.InProgress(1_800_000, hour))
        phone.take(listOf(playable("a"), playable("b")), QueueMode.REPLACE, null, null)
        assertEquals(mapOf("b" to 1_800_000L), pi.requests.single().places)

        pi.place = DevicePlace(1, "b", "🔈 Bar", 1_200_000, hour, atMs = now, beganFromMs = 1_800_000)
        phone.read()

        assertEquals(1_200_000L, rows.resumePositionMs(MediaItemId("b")))
        assertEquals(1_800_000L, places.others.value["b"]?.positionMs)
    }

    @Test
    fun `row 12, a send whose answer was lost is noted, and what was known before is carried over`() = runTest {
        val lost = listOf(
            HomeAnswer.No("no answer", unreachable = true),
            HomeAnswer.No("broken", 502),
            HomeAnswer.No("made no sense"),
        )
        lost.forEach { answer ->
            val pi = FakePi().apply { loses = answer }
            val request = TargetQueueRequest(listOf(episode), QueueMode.REPLACE, startAtMs = 720_000)
            book = PlaceBook()
            val fresh = PlacesFromDevices(rows, { null }, keep = { book = it }, clock = { now })
            val phone = phone(pi, fresh)
            rows.put("a", PlayState.InProgress(720_000, hour))
            phone.queue("bar", request)
            assertEquals("$answer", NotedPlace(720_000, hour, begun = Begun.TOLD), book.sentWith["a"])

            rows.put("a", PlayState.InProgress(1_800_000, hour))
            repeat(2) { phone.queue("bar", request) }

            assertEquals("$answer", true, book.sentWith["a"]?.movedBefore)
        }
    }

    private suspend fun FakePi.losesTheAnswerAfterAReset(): TargetsRepository {
        val phone = phone(this)
        phone.read()
        rows.put("a", PlayState.InProgress(720_000, hour))
        phone.queue("bar", TargetQueueRequest(listOf(episode), QueueMode.REPLACE))
        place = DevicePlace(1, "a", "🔈 Bar", 2_400_000, hour, atMs = now)
        now += 60_000
        DevicePlacesProgressStore(rows) { places }.setPlayed(MediaItemId("a"), false)
        loses = HomeAnswer.No("no answer", unreachable = true)
        phone.queue("bar", TargetQueueRequest(listOf(episode), QueueMode.REPLACE))
        return phone
    }

    @Test
    fun `row 12, marked as not played, then a send the Pi never took, it stays not played`() = runTest {
        val phone = FakePi().losesTheAnswerAfterAReset()

        phone.read()

        assertNull(reached())
        assertEquals(2_400_000L, places.others.value["a"]?.positionMs)
    }

    @Test
    fun `row 12, marked as not played, then a send the Pi did take, its newer place comes`() = runTest {
        val pi = FakePi()
        val phone = pi.losesTheAnswerAfterAReset()
        now += 60_000
        pi.place = DevicePlace(2, "a", "🔈 Bar", 600_000, hour, atMs = now)

        phone.read()

        assertEquals(600_000L, reached())
    }

    @Test
    fun `an older Pi that sends no places changes nothing`() = runTest {
        val pi = FakePi(sendsPlaces = false)
        rows.put("a", PlayState.InProgress(720_000, hour))
        val phone = phone(pi)

        repeat(3) { phone.read() }

        assertEquals(720_000L, reached())
    }

    @Test
    fun `marked as not played goes through to the book, so an older place stays away`() = runTest {
        val pi = FakePi()
        val phone = phone(pi)
        phone.read()
        val byHand = DevicePlacesProgressStore(rows) { places }
        rows.put("a", PlayState.InProgress(720_000, hour))
        phone.queue("bar", TargetQueueRequest(listOf(episode), QueueMode.REPLACE))
        pi.place = DevicePlace(1, "a", "🔈 Bar", 2_400_000, hour, atMs = now)
        now += 60_000

        byHand.setPlayed(MediaItemId("a"), false)
        phone.read()

        assertNull(reached())
        assertEquals(2_400_000L, places.others.value["a"]?.positionMs)
    }
}

package com.dewijones92.totum.targets

import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.targets.Begun
import com.dewijones92.totum.data.targets.DevicePlace
import com.dewijones92.totum.data.targets.DevicePlacesAnswer
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.QueueNotice
import com.dewijones92.totum.queue.RandomStarts
import com.dewijones92.totum.queue.ReachedOn
import com.dewijones92.totum.queue.SentTo
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
class AStartSaysWhereItsPlaceCameFromTest {

    private val minute = 60_000L
    private val hour = 60 * minute
    private val bar = "🔈 Bar"
    private val a = MediaItemId("a")
    private val tv = Target("lg-tv", "LG TV", TargetKind.TV)
    private var now = 1_700_000_000_000L
    private var loaded: String? = null

    private inner class Pi : TargetsApi {
        var shows = TargetState(tv)
        val controls = mutableListOf<Pair<String, TargetControl>>()

        override suspend fun targets() = HomeAnswer.Ok(TargetsAnswer(listOf(shows)))

        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> {
            shows = TargetState(tv, entries = request.items.map { TargetEntry(it) }, at = 0, playing = true)
            return HomeAnswer.Ok(shows)
        }

        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> {
            controls += id to control
            return HomeAnswer.Ok(shows)
        }
    }

    private val rows = RowsInMemory { now }
    private val places = PlacesFromDevices(rows, { loaded }, { null }, clock = { now })
    private val store = DevicePlacesProgressStore(rows) { places }
    private val controller = FakePlaybackController()
    private val pi = Pi()
    private val targets = TargetsRepository(
        pi,
        { Requester("me", "My phone") },
        InMemoryTargetColours(),
        TestScope(UnconfinedTestDispatcher()),
        resumePointMs = { store.resumePointForADevice(it) },
        places = places,
    )
    private val back = BackToThePhonesPlace(places, controller, targets)
    private val told = mutableListOf<QueueNotice.CarriedOn>()
    private val fromBar = ReachedOn("a", bar, insteadMs = 12 * minute)

    init {
        places.starts.tell = { told += it }
    }

    private fun episode(id: String) = PlayableItem(
        MediaItem(MediaItemId(id), SourceId("feed"), "Episode $id", publishedAt = null, duration = null),
        PlayHandle.Podcast(),
    )

    private fun answer(vararg held: DevicePlace) = DevicePlacesAnswer("e", held.size.toLong(), now, held.toList())

    private suspend fun heardTo40OnTheSpeaker() {
        places.arrived(answer())
        rows.put("a", PlayState.InProgress(12 * minute, hour))
        places.sent(places.asTheyStand(listOf("a")) { Begun.TOLD })
        now += minute
        places.arrived(answer(DevicePlace(1, "a", bar, 40 * minute, hour, atMs = now)))
        now += minute
    }

    private fun other() = places.others.value["a"]?.let { it.device to it.positionMs }

    @Test
    fun `each start at a speaker's place says so once, and lining the item up says nothing`() = runTest {
        heardTo40OnTheSpeaker()

        store.resumePositionMs(a)
        assertEquals("only lined up", emptyList<QueueNotice>(), told)

        repeat(2) {
            places.starts.starting(a)
            repeat(2) { store.resumePositionMs(a) }
        }

        assertEquals(List(2) { QueueNotice.CarriedOn(40 * minute, fromBar) }, told)
    }

    @Test
    fun `a random start says nothing, and neither does lining the item up after it`() = runTest {
        heardTo40OnTheSpeaker()
        val random =
            RandomStarts(store, null, backgroundScope, Random(3), startsHere = places.starts::startsElsewhere)
        random.assign(listOf(episode("a").item), "test", atRandom = false)

        places.starts.starting(a)
        assertEquals(0L, random.resumePositionMs(a))
        random.keepOnly(emptySet())
        assertEquals("lined up again", 40 * minute, random.resumePositionMs(a))

        assertEquals(emptyList<QueueNotice>(), told)
    }

    @Test
    fun `a tap on an item still loaded in the phone says so too`() = runTest {
        loaded = "a"
        heardTo40OnTheSpeaker()
        assertEquals("it waits", 12 * minute, rows.resumePositionMs(a))

        places.starts.starting(a)
        store.resumePositionMs(a)

        assertEquals(listOf(QueueNotice.CarriedOn(40 * minute, fromBar)), told)
    }

    @Test
    fun `a start at the phone's own place says nothing, also once the phone played on`() = runTest {
        rows.put("b", PlayState.InProgress(12 * minute, hour))
        heardTo40OnTheSpeaker()
        rows.put("a", PlayState.InProgress(41 * minute, hour))

        listOf("a", "b", "never heard").map(::MediaItemId).forEach {
            places.starts.starting(it)
            store.resumePositionMs(it)
        }

        assertEquals(emptyList<QueueNotice>(), told)
    }

    @Test
    fun `an item played on a device from another one's place says both, for a place that waits and one taken`() =
        runTest {
            val play = Redirected("lg-tv", "LG TV", listOf(episode("a")), QueueMode.PLAY, null, null, emptySet())
            loaded = "a"
            heardTo40OnTheSpeaker()

            targets.redirect(play)

            val there = fromBar.copy(playsOn = SentTo("lg-tv", "LG TV"))
            assertEquals(listOf(QueueNotice.CarriedOn(40 * minute, there)), told)
        }

    @Test
    fun `the button goes back to the phone's place, and the speaker's becomes the other one`() = runTest {
        heardTo40OnTheSpeaker()
        controller.play(
            episode("a").item,
            MediaKind.PODCAST,
            startPositionMs = 40 * minute,
            skipSegments = emptyList(),
            subtitles = emptyList(),
        )

        back.go(QueueNotice.CarriedOn(40 * minute, fromBar))

        assertEquals(12 * minute, controller.state.value?.positionMs)
        assertEquals(bar to 40 * minute, other())
    }

    @Test
    fun `the button does nothing once something else plays`() = runTest {
        heardTo40OnTheSpeaker()
        controller.play(episode("b").item, MediaKind.PODCAST, skipSegments = emptyList(), subtitles = emptyList())
        controller.seekTo(7 * minute)
        val there = fromBar.copy(playsOn = SentTo("lg-tv", "LG TV"))

        back.go(QueueNotice.CarriedOn(40 * minute, fromBar))
        back.go(QueueNotice.CarriedOn(40 * minute, there))

        assertEquals(7 * minute, controller.state.value?.positionMs)
        assertEquals(null to 12 * minute, other())
        assertEquals(emptyList<Pair<String, TargetControl>>(), pi.controls)
    }

    @Test
    fun `the button moves the device when the item plays there`() = runTest {
        targets.queue("lg-tv", TargetQueueRequest(listOf(episode("a").toBackup()), QueueMode.PLAY))

        back.go(QueueNotice.CarriedOn(40 * minute, fromBar.copy(playsOn = SentTo("lg-tv", "LG TV"))))

        assertEquals(listOf("lg-tv" to TargetControl(TargetAction.SEEK, positionMs = 12 * minute)), pi.controls)
    }
}

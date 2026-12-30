package com.dewijones92.totum.family

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.family.Adopted
import com.dewijones92.totum.data.family.AdoptedInMemory
import com.dewijones92.totum.data.family.ControlledDevice
import com.dewijones92.totum.data.family.FamilyId
import com.dewijones92.totum.data.family.FamilyPhone
import com.dewijones92.totum.data.family.FamilyTablet
import com.dewijones92.totum.data.family.FamilyTargets
import com.dewijones92.totum.data.family.FromAfar
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.di.fake.FamilyOnATable
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.kidlock.KidLock
import com.dewijones92.totum.kidlock.LockedOver
import com.dewijones92.totum.playback.PlaysOn
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.QueueNotice
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The phone's own way in, [FamilyTargets], against the device's real queue and its real kid lock. */
@OptIn(ExperimentalCoroutinesApi::class)
class APhoneControlsThisQueueTest {
    private val dispatcher = StandardTestDispatcher()

    private object NoOtherTargets : TargetsApi {
        override suspend fun targets(): HomeAnswer<TargetsAnswer> = HomeAnswer.Ok(TargetsAnswer(emptyList()))

        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> = error(id)

        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> = error(id)
    }

    private inner class World(test: TestScope) {
        val work = CoroutineScope(test.coroutineContext + SupervisorJob())
        val table = FamilyOnATable()
        val lock = KidLock()
        val player = FakePlaybackController()
        val active = MutableStateFlow(true)
        val told = mutableListOf<FromAfar>()
        val controllers = WatchedAdopted(AdoptedInMemory(listOf(Adopted("phone", "Example Phone", SECRET))))
        val queue = PlaybackQueue(
            controller = player,
            launcher = VideoPlaybackLauncher(
                VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
                player,
                FakeYouTubeWatchHistory(),
                InMemoryPlayHistoryStore(),
            ),
            scope = work,
        )
        private val around = ControlledQueue.Around(
            gameOpen = { lock.gameOpen.value },
        )
        private val tells = ToldFromAfar(lock.gameOpen, work) { told += it }
        val here = ControlledHere(controllers, lock.locked, work) { onShown ->
            FamilyTablet(
                { FamilyId("tablet", "Example Tablet") },
                table,
                controllers,
                ControlledDevice(ControlledQueue(queue, player, work, around)),
                { test.currentTime },
                dispatcher,
                onShown,
                tells::hear,
            )
        }
        val phone = FamilyPhone(
            me = { FamilyId("phone", "Example Phone") },
            relay = table,
            adopted = AdoptedInMemory(listOf(Adopted("tablet", "Example Tablet", SECRET))),
            elapsed = { test.currentTime },
            working = dispatcher,
        )
        val fromThePhone = FamilyTargets(NoOtherTargets, phone)

        fun ids() = queue.state.value.entries.map { it.item.item.id.value }

        suspend fun send(id: String, mode: QueueMode) = fromThePhone.queue(
            "tablet",
            TargetQueueRequest(listOf(item(id).toBackup()), mode, from = Requester("phone", "Example Phone")),
        )

        suspend fun order(control: TargetControl) = fromThePhone.control("tablet", control)
    }

    private fun item(id: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("feed"),
            title = id,
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://feed.test/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private fun inAWorld(test: suspend TestScope.(World) -> Unit) = runTest(dispatcher) {
        val world = World(this)
        world.queue.playAll(listOf("a", "b", "c").map(::item))
        world.here.start(world.active, world.queue.state)
        advanceTimeBy(1_000)
        try {
            test(world)
        } finally {
            world.work.cancel()
        }
    }

    @Test
    fun `a locked device does what the phone asks, says so at once and stays locked`() = inAWorld { world ->
        world.lock.lock("test", LockedOver.VIDEO)

        val sent = world.send("new", QueueMode.NEXT)
        assertTrue("$sent", sent is HomeAnswer.Ok)
        assertEquals(listOf("a", "new", "b", "c"), world.ids())
        assertEquals("a", world.player.state.value?.itemId?.value)

        world.order(TargetControl(TargetAction.NEXT))
        advanceTimeBy(1_000)
        assertEquals("new", world.player.state.value?.itemId?.value)
        world.order(TargetControl(TargetAction.PAUSE))
        assertFalse(world.player.state.value?.isPlaying == true)

        assertTrue(world.lock.locked.value)
        assertEquals(LockedOver.VIDEO, world.lock.over.value)
        assertEquals(3, world.told.size)
    }

    @Test
    fun `what is chosen while a game is open waits, and does not begin by itself when the game is over`() =
        inAWorld { world ->
            world.player.setPlaying(false)
            world.lock.lock("test", LockedOver.GAMES)

            val chosen = world.order(TargetControl(TargetAction.JUMP, itemId = "c"))
            assertTrue("$chosen", (chosen as HomeAnswer.Ok).value.gameOpen)
            world.send("new", QueueMode.PLAY)
            assertEquals(listOf("a", "new", "c", "b"), world.ids())
            val refused = world.order(TargetControl(TargetAction.PLAY)) as HomeAnswer.No
            assertTrue(refused.reason, refused.reason.startsWith("🎮"))

            world.lock.unlock("test")
            advanceTimeBy(60_000)
            assertEquals("a", world.player.state.value?.itemId?.value)
            assertFalse(world.player.state.value?.isPlaying == true)
            assertEquals("nothing that plays was changed", emptyList<FromAfar>(), world.told)
        }

    @Test
    fun `a game is told nothing, and after it only the last change of what plays`() = inAWorld { world ->
        world.player.playsOnFlow.value = PlaysOn("Example TV", showsPictures = true)
        world.lock.lock("test", LockedOver.GAMES)

        world.order(TargetControl(TargetAction.NEXT))
        advanceTimeBy(1_000)
        world.order(TargetControl(TargetAction.PAUSE))
        world.send("new", QueueMode.END)
        assertFalse(world.player.state.value?.isPlaying == true)
        assertEquals("while the game is open", emptyList<FromAfar>(), world.told)

        world.lock.unlock("test")
        advanceTimeBy(1_000)
        val told = world.told.single() as FromAfar.Controlled
        assertEquals(TargetAction.PAUSE, told.control.action)

        world.lock.lock("test", LockedOver.GAMES)
        world.lock.unlock("test")
        advanceTimeBy(1_000)
        assertEquals("said once", 1, world.told.size)
    }

    @Test
    fun `behind the lock nobody can let a phone ask, and nobody can end it`() = inAWorld { world ->
        assertTrue(world.here.letAPhoneAsk())
        world.lock.lock("test", LockedOver.VIDEO)
        advanceTimeBy(1_000)

        assertFalse(world.here.letAPhoneAsk())
        assertFalse(world.here.end())
        assertEquals("Example Phone", world.here.controller.value)

        world.lock.unlock("test")
        assertTrue(world.here.end())
        advanceTimeBy(1_000)
        assertNull(world.here.controller.value)
    }

    @Test
    fun `ended on the phone it counts there at once, and the device lets go and says so`() = inAWorld { world ->
        val ending = world.work.launch { world.phone.end("tablet") }
        runCurrent()
        assertTrue("the phone waits for nobody", world.phone.devices().isEmpty())

        advanceTimeBy(1_000)
        assertNull(world.here.controller.value)
        assertTrue("it was answered", ending.isCompleted)
        assertTrue(world.told.single() is FromAfar.LetGo)
    }

    @Test
    fun `the kid lock shuts the door that is open, and the page hears of it`() = inAWorld { world ->
        world.here.letAPhoneAsk()
        assertTrue(world.here.asking.value)

        world.lock.lock("test", LockedOver.VIDEO)
        advanceTimeBy(1_000)
        assertFalse(world.here.asking.value)

        world.lock.unlock("test")
        advanceTimeBy(1_000)
        assertFalse("not by itself", world.here.asking.value)
        assertTrue(world.here.letAPhoneAsk())
        assertTrue(world.here.asking.value)
    }

    @Test
    fun `what is sent to a device that plays nothing is said to be starting until it plays`() = inAWorld { world ->
        world.player.setPlaying(false)

        val sent = (world.send("new", QueueMode.PLAY) as HomeAnswer.Ok).value
        assertTrue("whoever sent it waits for more", sent.starting)
        assertFalse(sent.playing)

        advanceTimeBy(2_000)
        val seen = (world.fromThePhone.targets() as HomeAnswer.Ok).value.targets.single()
        assertFalse(seen.starting)
        assertTrue(seen.playing)
        assertEquals("new", seen.current?.item?.itemId)
    }

    @Test
    fun `whoever holds it is not told of what was in the queue already`() = inAWorld { world ->
        val notices = mutableListOf<QueueNotice>()
        world.work.launch { world.queue.notices.collect { notices += it } }
        runCurrent()

        world.send("b", QueueMode.END)
        world.send("c", QueueMode.NEXT)
        advanceTimeBy(1_000)

        assertEquals(emptyList<QueueNotice>(), notices)
    }

    @Test
    fun `whoever holds it is told how many came, not how many were sent`() = inAWorld { world ->
        val onThePhoneOnly = item("y").copy(handle = PlayHandle.LocalVideo("/phone/y"))
        val request = TargetQueueRequest(
            listOf(item("x"), onThePhoneOnly, item("z")).map { it.toBackup() },
            QueueMode.END,
            from = Requester("phone", "Example Phone"),
        )

        assertTrue(world.fromThePhone.queue("tablet", request) is HomeAnswer.Ok)

        assertEquals(2, (world.told.single() as FromAfar.Sent).items)
        assertEquals(listOf("a", "b", "c", "x", "z"), world.ids())
    }

    @Test
    fun `it listens for ten minutes after the app was left, and again when it is back`() = inAWorld { world ->
        world.active.value = false
        advanceTimeBy(9 * MINUTE_MS)
        assertTrue(world.send("late", QueueMode.END) is HomeAnswer.Ok)

        advanceTimeBy(2 * MINUTE_MS)
        val listened = world.table.listened
        advanceTimeBy(30 * MINUTE_MS)
        assertEquals("asleep asks nothing", listened, world.table.listened)
        assertTrue(world.send("too-late", QueueMode.END) is HomeAnswer.No)
        assertEquals(listOf("a", "b", "c", "late"), world.ids())

        world.active.value = true
        advanceTimeBy(1_000)
        assertTrue(world.send("back", QueueMode.END) is HomeAnswer.Ok)
    }

    private companion object {
        const val SECRET = "a secret of two"
        const val MINUTE_MS = 60_000L
    }
}

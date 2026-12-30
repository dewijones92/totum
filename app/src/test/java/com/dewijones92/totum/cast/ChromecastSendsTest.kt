package com.dewijones92.totum.cast

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayReason
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.playback.cast.airplay.HapCredentials
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.PairedTvsInMemory
import com.dewijones92.totum.playback.cast.tv.StayChoice
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.targets.InMemoryTargetColours
import com.dewijones92.totum.targets.TargetsRepository
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChromecastSendsTest {

    private val tv = tv("Living Room")
    private val kitchen = tv("Kitchen")
    private val dlna = tv("Bedroom").copy(protocol = DiscoveredProtocol.DLNA, routeId = null)
    private val episode = item("ep-1")
    private val song = item("song-1", MediaContentKind.MUSIC)
    private val list = listOf(item("a"), item("b"), item("c")).map { it.asPlayable() }

    private fun tv(name: String) = DiscoveredDevice(
        id = "cc-$name",
        name = name,
        host = "192.168.1.10",
        port = 8009,
        protocol = DiscoveredProtocol.CHROMECAST,
        routeId = "route-$name",
    )

    private fun item(id: String, kind: MediaContentKind = MediaContentKind.STANDARD) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("feed-1"),
        title = "Title of $id",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://cdn.example.com/$id.mp3"),
        contentKind = kind,
    )

    private class HomeWithASpeaker : TargetsApi {
        val asked = mutableListOf<String>()
        private val speaker = TargetState(Target("speaker", "Speaker"))

        override suspend fun targets() = HomeAnswer.Ok(TargetsAnswer(listOf(speaker)))

        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> {
            asked += request.items.map { it.itemId }
            return HomeAnswer.Ok(speaker)
        }

        override suspend fun control(id: String, control: TargetControl) = HomeAnswer.Ok(speaker)
    }

    private object TakesAnyPin : NearbyPairing {
        override fun begin() = Unit
        override fun finish(pin: String, choice: StayChoice?): HapCredentials? = null
        override fun close() = Unit
    }

    private class Rig(scope: TestScope) {
        val work = CoroutineScope(scope.coroutineContext + SupervisorJob())
        val starts = CastStarts { scope.currentTime }
        val operations = Operations()
        val scanner = EmptyNearbyScanner()
        val playback = FakePlaybackController()
        val queue = PlaybackQueue(
            controller = playback,
            launcher = VideoPlaybackLauncher(
                VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
                playback,
                FakeYouTubeWatchHistory(),
                InMemoryPlayHistoryStore(),
            ),
            scope = work,
        )
        var phoneSelected = 0
        var settled = 0
        var settlesForMs = 0L
        var session = Any()
        val home = HomeWithASpeaker()
        val targets: TargetsRepository = TargetsRepository(
            home,
            { Requester("me", "My phone") },
            InMemoryTargetColours(),
            work,
            phonePicked = ::phoneIsPicked,
            working = StandardTestDispatcher(scope.testScheduler),
        )
        var homeDevice: String?
            get() = targets.lastUsed
            set(id) = targets.select(id)

        val nearby = NearbyDeviceController(
            scanner = scanner,
            credentials = InMemoryAirPlayCredentialStore(),
            playbackController = playback,
            selectPhoneTarget = {
                phoneSelected++
                targets.select(null)
            },
            playOnPhone = { queue.playNow(it) },
            tvs = PairedTvsInMemory("phone-1", "A phone"),
            ports = DeviceSendPorts(
                starts = starts,
                operations = operations,
                connecting = { "Connecting to $it" },
                settleHandOver = {
                    settled++
                    delay(settlesForMs)
                },
                playsAskedFor = queue.playsAskedFor,
                homeDevicePicks = targets.devicePicks,
            ),
            scope = work,
            ioDispatcher = StandardTestDispatcher(scope.testScheduler),
            pairingFactory = { TakesAnyPin },
        )

        init {
            queue.destination = targets
            scanner.onSelected = { route ->
                starts.chosen(route.removePrefix("route-"), route)
                session = Any()
                starts.sessionStarting(session, null)
                true
            }
        }

        private fun phoneIsPicked() {
            nearby.giveUp("this phone was chosen")
        }

        fun picksThisPhone() = targets.choose(targets.options.value.single { it.isPhone })
        fun fails() = starts.failed(session, "code 2278")
        fun connects(name: String = "Living Room") = starts.connected(session, name)
        fun playsAListOnThePhone(list: List<PlayableItem>) = queue.playAll(list)
    }

    private fun rigged(body: TestScope.(Rig) -> Unit) = runTest {
        val rig = Rig(this)
        body(rig)
        rig.work.cancel()
    }

    @Test
    fun `an item for a TV that fails at once starts nowhere, and what was loaded stays as it was`() = rigged { rig ->
        rig.playsAListOnThePhone(list)
        runCurrent()
        val before = rig.queue.state.value
        val loaded = rig.playback.state.value

        rig.nearby.playItemOnNearby(episode, tv)
        advanceTimeBy(100)
        rig.fails()
        advanceTimeBy(60_000)

        assertEquals(listOf("a"), rig.playback.played.toList())
        assertEquals(loaded, rig.playback.state.value)
        assertEquals(before.entries, rig.queue.state.value.entries)
        assertEquals("the device chosen before is still the one that plays", 0, rig.phoneSelected)
        assertEquals("Living Room", rig.starts.toSay.value?.device)
    }

    @Test
    fun `nothing starts on the phone while the TV is still connecting`() = rigged { rig ->
        rig.nearby.playItemOnNearby(episode, tv)
        advanceTimeBy(19_000)

        assertTrue(rig.playback.played.isEmpty())
        assertEquals(listOf("Connecting to Living Room"), rig.operations.running.value.map { it.subject })
    }

    @Test
    fun `an item for a TV that connects plays, after what was loaded has moved over`() = rigged { rig ->
        rig.playsAListOnThePhone(list)
        runCurrent()

        rig.nearby.playItemOnNearby(episode, tv)
        advanceTimeBy(3_000)
        rig.connects()
        runCurrent()

        assertEquals(listOf("a", "ep-1"), rig.playback.played.toList())
        assertEquals(1, rig.settled)
        assertEquals(1, rig.phoneSelected)
        assertTrue(rig.operations.running.value.isEmpty())
    }

    private fun TestScope.whileTheLoadedItemMovesOver(
        rig: Rig,
        sessionName: String = "Living Room",
        meanwhile: () -> Unit,
    ) {
        rig.settlesForMs = 15_000
        rig.playsAListOnThePhone(list)
        runCurrent()
        rig.nearby.playItemOnNearby(episode, tv)
        runCurrent()
        rig.connects(sessionName)
        advanceTimeBy(5_000)
        meanwhile()
        advanceTimeBy(60_000)
    }

    @Test
    fun `a second item for the TV while the first waits for the hand-over is the only one that plays`() =
        rigged { rig ->
            whileTheLoadedItemMovesOver(rig) { rig.nearby.playItemOnNearby(song, tv) }

            assertEquals(listOf("a", "song-1"), rig.playback.played.toList())
        }

    @Test
    fun `something played in the ordinary way during the hand-over is not played over`() = rigged { rig ->
        whileTheLoadedItemMovesOver(rig) { rig.playsAListOnThePhone(listOf(song.asPlayable())) }

        assertEquals(listOf("a", "song-1"), rig.playback.played.toList())
    }

    @Test
    fun `an item sent to the TV after something else was played is the last word`() = rigged { rig ->
        whileTheLoadedItemMovesOver(rig) {
            rig.playsAListOnThePhone(listOf(song.asPlayable()))
            runCurrent()
            rig.nearby.playItemOnNearby(item("ep-2"), tv)
        }

        assertEquals("ep-2", rig.playback.played.last())
        assertTrue("ep-1" !in rig.playback.played)
    }

    @Test
    fun `the queue going on by itself during the hand-over does not lose the chosen item`() = rigged { rig ->
        whileTheLoadedItemMovesOver(rig) {
            rig.work.launch { rig.queue.playNow(list[1], reason = PlayReason.Next(null)) }
        }

        assertEquals(listOf("a", "b", "ep-1"), rig.playback.played.toList())
    }

    @Test
    fun `another device chosen during the hand-over ends the wait, and the TV stays connected`() = rigged { rig ->
        whileTheLoadedItemMovesOver(rig) { rig.nearby.connect(dlna) }

        assertEquals(listOf("a"), rig.playback.played.toList())
        assertEquals(listOf(dlna), rig.playback.nearbyConnects.map { it.first })
        assertTrue(rig.scanner.letGoRoutes.isEmpty())
    }

    @Test
    fun `the queue going on by itself while a PIN is asked for does not lose the chosen item`() = rigged { rig ->
        val totumTv = dlna.copy(id = "totum-tv-1", protocol = DiscoveredProtocol.TOTUM_TV, deviceId = "tv-1")
        rig.playsAListOnThePhone(list)
        runCurrent()
        rig.nearby.playItemOnNearby(episode, totumTv)
        advanceTimeBy(5_000)

        rig.work.launch { rig.queue.playNow(list[1], reason = PlayReason.Next(null)) }
        advanceTimeBy(5_000)
        assertTrue(rig.nearby.pairingState.value is NearbyPairingUiState.AwaitingPin)
        rig.nearby.submitPin("246810")
        advanceTimeBy(60_000)

        assertEquals(listOf("a", "b", "ep-1"), rig.playback.played.toList())
    }

    private fun TestScope.whileTheTvConnects(rig: Rig, meanwhile: () -> Unit) {
        rig.nearby.playItemOnNearby(episode, tv)
        advanceTimeBy(5_000)
        meanwhile()
        advanceTimeBy(5_000)
        rig.connects()
        advanceTimeBy(60_000)
        assertEquals("the TV stays connected", "Living Room", rig.starts.device.value)
        assertTrue(rig.scanner.letGoRoutes.isEmpty())
    }

    @Test
    fun `something played on the phone while the TV connects is not played over`() = rigged { rig ->
        rig.playsAListOnThePhone(list)
        runCurrent()
        whileTheTvConnects(rig) { rig.playsAListOnThePhone(listOf(song.asPlayable())) }

        assertEquals(listOf("a", "song-1"), rig.playback.played.toList())
    }

    @Test
    fun `the same with nothing loaded when the TV was chosen`() = rigged { rig ->
        whileTheTvConnects(rig) { rig.playsAListOnThePhone(listOf(song.asPlayable())) }

        assertEquals(listOf("song-1"), rig.playback.played.toList())
    }

    @Test
    fun `a home device chosen while the TV connects stays chosen, and the item is dropped`() = rigged { rig ->
        rig.homeDevice = "bedroom speaker"
        whileTheTvConnects(rig) { rig.homeDevice = "speaker" }

        assertEquals("speaker", rig.homeDevice)
        assertEquals(0, rig.phoneSelected)
        assertTrue(rig.playback.played.isEmpty())
    }

    @Test
    fun `a home device chosen after a TV with no item stays chosen as well`() = rigged { rig ->
        rig.nearby.connect(tv)
        runCurrent()
        rig.homeDevice = "speaker"
        rig.connects()
        runCurrent()

        assertEquals("speaker", rig.homeDevice)
    }

    @Test
    fun `the TV tapped once more after a home device is the last word`() = rigged { rig ->
        whileTheTvConnects(rig) {
            rig.homeDevice = "speaker"
            rig.nearby.connect(tv)
        }

        assertNull(rig.homeDevice)
        assertEquals(listOf("ep-1"), rig.playback.played.toList())
    }

    @Test
    fun `a home device chosen before the TV gives way to the TV once it is there`() = rigged { rig ->
        rig.homeDevice = "speaker"
        whileTheTvConnects(rig) { assertEquals("speaker", rig.homeDevice) }

        assertNull(rig.homeDevice)
        assertEquals(listOf("ep-1"), rig.playback.played.toList())
    }

    @Test
    fun `the chosen home device picked once more while the TV connects is a newer choice too`() = rigged { rig ->
        rig.homeDevice = "speaker"
        whileTheTvConnects(rig) { rig.homeDevice = "speaker" }

        assertEquals("speaker", rig.homeDevice)
        assertTrue(rig.playback.played.isEmpty())
    }

    @Test
    fun `a song played on the chosen home device while the TV connects is not played over`() = rigged { rig ->
        rig.work.launch { rig.targets.refresh("test") }
        rig.homeDevice = "speaker"
        runCurrent()
        whileTheTvConnects(rig) { rig.work.launch { rig.queue.playNow(song.asPlayable()) } }

        assertEquals(listOf("song-1"), rig.home.asked)
        assertEquals("speaker", rig.homeDevice)
        assertTrue(rig.playback.played.isEmpty())
    }

    @Test
    fun `the queue going on by itself while the TV connects does not lose the chosen item`() = rigged { rig ->
        rig.playsAListOnThePhone(list)
        runCurrent()
        whileTheTvConnects(rig) { rig.work.launch { rig.queue.playNow(list[1], reason = PlayReason.Next(null)) } }

        assertEquals(listOf("a", "b", "ep-1"), rig.playback.played.toList())
    }

    @Test
    fun `an item sent to the TV again after something was played on the phone is the last word`() = rigged { rig ->
        whileTheTvConnects(rig) {
            rig.playsAListOnThePhone(listOf(song.asPlayable()))
            runCurrent()
            rig.nearby.playItemOnNearby(item("ep-2"), tv)
        }

        assertEquals(listOf("song-1", "ep-2"), rig.playback.played.toList())
    }

    @Test
    fun `a home device chosen during the hand-over does not get the TV's item`() = rigged { rig ->
        whileTheLoadedItemMovesOver(rig) { rig.homeDevice = "speaker" }

        assertEquals(listOf("a"), rig.playback.played.toList())
    }

    @Test
    fun `a TV that is gone during the hand-over does not make the item start on the phone`() = rigged { rig ->
        whileTheLoadedItemMovesOver(rig) { rig.starts.ended() }

        assertEquals(listOf("a"), rig.playback.played.toList())
        assertTrue(rig.operations.running.value.isEmpty())
    }

    @Test
    fun `another TV that is the connected one after the hand-over does not get the item`() = rigged { rig ->
        whileTheLoadedItemMovesOver(rig) {
            rig.starts.ended()
            rig.starts.connected(Any(), "Bedroom")
        }

        assertEquals("Bedroom", rig.starts.device.value)
        assertEquals(listOf("a"), rig.playback.played.toList())
    }

    @Test
    fun `a TV whose session has another name than the list gets its item`() = rigged { rig ->
        whileTheLoadedItemMovesOver(rig, sessionName = "Living Room TV") {}

        assertEquals("Living Room TV", rig.starts.device.value)
        assertEquals(listOf("a", "ep-1"), rig.playback.played.toList())
    }

    @Test
    fun `a second item for a TV whose session has another name plays at once`() = rigged { rig ->
        rig.nearby.playItemOnNearby(episode, tv)
        runCurrent()
        rig.connects("Living Room TV")
        runCurrent()

        rig.nearby.playItemOnNearby(song, tv)
        runCurrent()

        assertEquals(listOf("ep-1", "song-1"), rig.playback.played.toList())
        assertEquals("the route is not chosen again", listOf("route-Living Room"), rig.scanner.selectedRoutes)
        assertEquals("nothing has to move over a second time", 0, rig.settled)
    }

    @Test
    fun `Cancel during the hand-over leaves the TV connected and does not play the item`() = rigged { rig ->
        whileTheLoadedItemMovesOver(rig) { rig.operations.cancel(rig.operations.running.value.single().id) }

        assertEquals(listOf("a"), rig.playback.played.toList())
        assertTrue(rig.scanner.letGoRoutes.isEmpty())
        assertEquals("Living Room", rig.starts.device.value)
    }

    @Test
    fun `with nothing loaded there is no hand-over to wait for`() = rigged { rig ->
        rig.nearby.playItemOnNearby(episode, tv)
        runCurrent()
        rig.connects()
        runCurrent()

        assertEquals(listOf("ep-1"), rig.playback.played.toList())
        assertEquals(0, rig.settled)
    }

    @Test
    fun `an item for the TV that is connected already plays at once`() = rigged { rig ->
        rig.connects()

        rig.nearby.playItemOnNearby(episode, tv)
        runCurrent()

        assertEquals(listOf("ep-1"), rig.playback.played.toList())
        assertTrue(rig.scanner.selectedRoutes.isEmpty())
    }

    @Test
    fun `a Chromecast whose session ended for another device is connected to afresh when it is chosen again`() =
        rigged { rig ->
            rig.nearby.playItemOnNearby(episode, tv)
            runCurrent()
            rig.connects()
            runCurrent()

            rig.nearby.playItemOnNearby(song, tv)
            runCurrent()
            assertEquals("its session is there", listOf("route-Living Room"), rig.scanner.selectedRoutes)

            rig.starts.ended()
            rig.nearby.playItemOnNearby(episode, tv)
            runCurrent()
            assertEquals(listOf("route-Living Room", "route-Living Room"), rig.scanner.selectedRoutes)
            assertEquals("not before it is connected", listOf("ep-1", "song-1"), rig.playback.played.toList())
            rig.connects()
            runCurrent()
            assertEquals(listOf("ep-1", "song-1", "ep-1"), rig.playback.played.toList())
        }

    @Test
    fun `Try again sends the same item once more, and it plays when the TV connects`() = rigged { rig ->
        rig.nearby.playItemOnNearby(episode, tv)
        runCurrent()
        rig.fails()
        runCurrent()

        rig.nearby.sends.tryAgain(rig.starts.toSay.value!!)
        runCurrent()
        rig.connects()
        runCurrent()

        assertEquals(listOf("route-Living Room", "route-Living Room"), rig.scanner.selectedRoutes)
        assertEquals(listOf("ep-1"), rig.playback.played.toList())
    }

    @Test
    fun `Try again on a later start that had no item does not bring an old item back`() = rigged { rig ->
        rig.nearby.playItemOnNearby(episode, tv)
        runCurrent()
        rig.fails()
        runCurrent()
        rig.starts.chosen("Living Room", "route-Living Room")
        rig.starts.sessionStarting(rig.session, null)
        rig.fails()

        rig.nearby.sends.tryAgain(rig.starts.toSay.value!!)
        runCurrent()
        rig.connects()
        runCurrent()

        assertTrue(rig.playback.played.isEmpty())
        assertEquals("Living Room", rig.starts.device.value)
    }

    @Test
    fun `two fast taps on the same TV are one try`() = rigged { rig ->
        rig.nearby.playItemOnNearby(episode, tv)
        runCurrent()
        rig.nearby.playItemOnNearby(episode, tv)
        runCurrent()
        rig.connects()
        runCurrent()

        assertEquals(listOf("route-Living Room"), rig.scanner.selectedRoutes)
        assertEquals(listOf("ep-1"), rig.playback.played.toList())
    }

    @Test
    fun `another item for the TV that is connecting takes the first one's place`() = rigged { rig ->
        rig.nearby.playItemOnNearby(episode, tv)
        runCurrent()
        rig.nearby.playItemOnNearby(song, tv)
        runCurrent()
        rig.connects()
        runCurrent()

        assertEquals(listOf("route-Living Room"), rig.scanner.selectedRoutes)
        assertEquals(listOf("song-1"), rig.playback.played.toList())
    }

    @Test
    fun `another TV chosen meanwhile lets go of the first, and only the second gets its item`() = rigged { rig ->
        rig.nearby.playItemOnNearby(episode, tv)
        runCurrent()
        val first = rig.session
        rig.nearby.playItemOnNearby(song, kitchen)
        runCurrent()
        rig.starts.failed(first, "code 2002")
        rig.connects("Kitchen")
        runCurrent()

        assertEquals(listOf("route-Living Room"), rig.scanner.letGoRoutes)
        assertEquals(listOf("song-1"), rig.playback.played.toList())
        assertNull(rig.starts.toSay.value)
    }

    private fun TestScope.thisPhoneIsPickedWhileTheTvConnects(rig: Rig, item: MediaItem?) {
        if (item == null) rig.nearby.connect(tv) else rig.nearby.playItemOnNearby(item, tv)
        advanceTimeBy(5_000)
        rig.picksThisPhone()
        runCurrent()
        rig.fails()
        advanceTimeBy(60_000)

        assertEquals(listOf("route-Living Room"), rig.scanner.letGoRoutes)
        assertNull(rig.starts.toSay.value)
        assertTrue(rig.operations.running.value.isEmpty())
    }

    @Test
    fun `This phone picked while the TV connects lets go of the TV, starts nothing and says nothing`() =
        rigged { rig ->
            thisPhoneIsPickedWhileTheTvConnects(rig, episode)

            assertTrue(rig.playback.played.isEmpty())
        }

    @Test
    fun `This phone picked while a TV with no item connects lets go of the TV as well`() = rigged { rig ->
        thisPhoneIsPickedWhileTheTvConnects(rig, item = null)

        assertEquals(0, rig.phoneSelected)
    }

    @Test
    fun `an item played on This phone while the TV connects plays once, and the TV is let go`() = rigged { rig ->
        rig.nearby.playItemOnNearby(episode, tv)
        advanceTimeBy(5_000)
        rig.picksThisPhone()
        rig.work.launch { rig.queue.playNow(song.asPlayable()) }
        advanceTimeBy(60_000)

        assertEquals(listOf("song-1"), rig.playback.played.toList())
        assertEquals(listOf("route-Living Room"), rig.scanner.letGoRoutes)
    }

    @Test
    fun `This phone picked during the hand-over drops the item and leaves the TV as it is`() = rigged { rig ->
        whileTheLoadedItemMovesOver(rig) { rig.picksThisPhone() }

        assertEquals(listOf("a"), rig.playback.played.toList())
        assertTrue(rig.scanner.letGoRoutes.isEmpty())
        assertEquals("Living Room", rig.starts.device.value)
    }

    @Test
    fun `Cancel lets go of the TV, starts nothing and says nothing`() = rigged { rig ->
        rig.nearby.playItemOnNearby(episode, tv)
        runCurrent()

        rig.operations.cancel(rig.operations.running.value.single().id)
        runCurrent()
        rig.fails()
        advanceTimeBy(60_000)

        assertEquals(listOf("route-Living Room"), rig.scanner.letGoRoutes)
        assertTrue(rig.playback.played.isEmpty())
        assertNull(rig.starts.toSay.value)
        assertTrue(rig.operations.running.value.isEmpty())
    }

    @Test
    fun `a TV that connects after the wait is the device, and does not get the item by itself`() = rigged { rig ->
        rig.nearby.playItemOnNearby(episode, tv)
        advanceTimeBy(CastStarts.WAIT_MS + 1)
        assertEquals(CastTrouble.SAID_NOTHING, rig.starts.toSay.value?.trouble)

        rig.connects()
        advanceTimeBy(60_000)

        assertEquals("Living Room", rig.starts.device.value)
        assertTrue(rig.playback.played.isEmpty())
    }

    @Test
    fun `a TV that is gone from the list is said at once and starts nothing`() = rigged { rig ->
        rig.scanner.onSelected = { false }
        rig.nearby.playItemOnNearby(episode, tv)
        runCurrent()

        assertEquals(CastTrouble.NOT_THERE, rig.starts.toSay.value?.trouble)
        assertTrue(rig.playback.played.isEmpty())
    }

    @Test
    fun `a song goes the same way, a failure first and then the TV`() = rigged { rig ->
        rig.nearby.playItemOnNearby(song, tv)
        runCurrent()
        rig.fails()
        advanceTimeBy(60_000)
        assertTrue(rig.playback.played.isEmpty())

        rig.nearby.sends.tryAgain(rig.starts.toSay.value!!)
        runCurrent()
        rig.connects()
        runCurrent()

        assertEquals(listOf("song-1"), rig.playback.played.toList())
    }

    @Test
    fun `a TV chosen for a whole list starts nothing when it fails, and the list plays once it is there`() =
        rigged { rig ->
            rig.nearby.connect(tv)
            runCurrent()
            rig.fails()
            advanceTimeBy(60_000)
            assertTrue(rig.playback.played.isEmpty())
            assertTrue(rig.queue.state.value.entries.isEmpty())

            rig.nearby.sends.tryAgain(rig.starts.toSay.value!!)
            runCurrent()
            rig.connects()
            runCurrent()
            rig.queue.playAll(list)
            runCurrent()

            assertEquals(listOf("a"), rig.playback.played.toList())
            assertEquals(listOf("a", "b", "c"), rig.queue.state.value.entries.map { it.item.item.id.value })
        }
}

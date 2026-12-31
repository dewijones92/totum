package com.dewijones92.totum.cast

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.playback.cast.airplay.HapCredentials
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.PairedTvsInMemory
import com.dewijones92.totum.playback.cast.tv.StayChoice
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.targets.PhoneRun
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AnItemForASlowTvTest {

    private val slowTv = tv("Slow TV")
    private val otherTv = tv("Other TV")
    private val totumTv = DiscoveredDevice(
        id = "totum-tv-1",
        name = "Totum TV",
        host = "192.168.1.30",
        port = 8766,
        protocol = DiscoveredProtocol.TOTUM_TV,
        deviceId = "tv-1",
        requiresPairing = true,
    )

    private fun tv(name: String) = DiscoveredDevice(
        id = "dlna-$name",
        name = name,
        host = "192.168.1.20",
        port = 1600,
        protocol = DiscoveredProtocol.DLNA,
        descriptionUrl = "http://192.168.1.20:1600/desc.xml",
    )

    private fun film(id: String) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("feed-1"),
        title = "Film $id",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://cdn.example.com/$id.mp4"),
    )

    private inner class Rig(private val test: TestScope) {
        val playback = FakePlaybackController().apply { nearbyAnswersAtOnce = false }
        val played = mutableListOf<String>()
        val playedRuns = mutableListOf<Pair<List<String>, String>>()
        val pairedTvs = PairedTvsInMemory("phone-1", "A phone").apply { keep("tv-1", "a secret", StayChoice.MINE) }
        val operations = Operations()
        var phoneSelected = 0
        val shown: List<String> get() = operations.running.value.map { it.subject }
        val playsAskedFor = MutableStateFlow(0L)
        val homeDevicePicks = MutableStateFlow(0L)
        val starts = CastStarts { test.testScheduler.currentTime }
        private var session = Any()
        private val scanner = EmptyNearbyScanner(listOf(slowTv, otherTv)).apply {
            onSelected = { route ->
                starts.chosen(route.removePrefix("route-"), route)
                session = Any()
                starts.sessionStarting(session, null)
                true
            }
        }
        val controller = NearbyDeviceController(
            scanner = scanner,
            credentials = InMemoryAirPlayCredentialStore(),
            playbackController = playback,
            selectPhoneTarget = { phoneSelected++ },
            playOnPhone = { played += it.item.id.value },
            playRunOnPhone = { run -> playedRuns += run.items.map { it.item.id.value } to run.start.item.id.value },
            ports = DeviceSendPorts(
                starts,
                operations = operations,
                connecting = { "Connecting to $it" },
                settleHandOver = {},
                playsAskedFor = playsAskedFor,
                homeDevicePicks = homeDevicePicks,
            ),
            scope = test.backgroundScope,
            tvs = pairedTvs,
            ioDispatcher = StandardTestDispatcher(test.testScheduler),
            pairingFactory = { KnowsItsPin },
        )

        fun chooses(id: String, on: DiscoveredDevice = slowTv) {
            controller.playItemOnNearby(film(id), on)
            test.runCurrent()
        }

        fun waits(ms: Long) {
            test.advanceTimeBy(ms)
            test.runCurrent()
        }

        fun cancelsInTheStrip() {
            operations.cancel(operations.running.value.single().id)
            waits(1_000)
            assertEquals(emptyList<String>(), shown)
            assertEquals(Operations.CANCELLED_FROM_STRIP, playback.nearbyAbandons.last())
        }

        fun theChromecastConnects(name: String) {
            starts.connected(session, name)
            test.runCurrent()
        }

        fun answers(device: DiscoveredDevice = slowTv) {
            playback.nearbyAnswers(device)
            test.runCurrent()
        }
    }

    private object KnowsItsPin : NearbyPairing {
        override fun begin() = Unit
        override fun finish(pin: String, choice: StayChoice?): HapCredentials? {
            check(pin == "246810") { "that is not the TV's PIN" }
            return null
        }

        override fun close() = Unit
    }

    private fun rigged(body: Rig.() -> Unit) = runTest { Rig(this).body() }

    @Test
    fun `a TV that needs fifteen seconds to connect plays the chosen item once`() = rigged {
        chooses("a")
        waits(15_000)
        assertEquals(emptyList<String>(), played)

        answers()
        waits(60_000)

        assertEquals(listOf("a"), played)
    }

    @Test
    fun `the progress strip says that a TV is being connected to until it answers`() = rigged {
        chooses("a")
        assertEquals(listOf("Connecting to Slow TV"), shown)
        answers()
        assertEquals(emptyList<String>(), shown)

        controller.connect(otherTv)
        waits(1_000)
        assertEquals("without an item of its own too", listOf("Connecting to ${otherTv.name}"), shown)
        playback.nearbyFails(otherTv, "❌ it did not answer")
        waits(1_000)
        assertEquals(emptyList<String>(), shown)
    }

    @Test
    fun `cancel in the progress strip gives the TV up, and it gets nothing when it answers after all`() {
        listOf(slowTv, slowTv.copy(id = "airplay-Slow TV", protocol = DiscoveredProtocol.AIRPLAY)).forEach { device ->
            rigged {
                chooses("a", on = device)
                cancelsInTheStrip()

                answers(device)
                waits(60_000)
                assertEquals("${device.protocol}", emptyList<String>(), played)
            }
        }
    }

    @Test
    fun `cancel without an item gives the TV up as well`() = rigged {
        controller.connect(slowTv)
        waits(1_000)
        cancelsInTheStrip()

        answers()
        waits(60_000)
        assertEquals(emptyList<String>(), played)
    }

    @Test
    fun `cancel lets go of the item too, so the TV tapped later does not get it`() = rigged {
        chooses("a")
        cancelsInTheStrip()

        controller.connect(slowTv)
        waits(1_000)
        assertEquals("nothing is chosen for it", true, playback.nearbyConnects.last().third)
        answers()
        waits(60_000)

        assertEquals(emptyList<String>(), played)
    }

    @Test
    fun `a second item chosen for the same slow TV is the only one that plays`() = rigged {
        chooses("a")
        waits(1_000)
        chooses("b")
        waits(1_000)

        answers()

        assertEquals(listOf("b"), played)
    }

    @Test
    fun `a TV let go while it connects gets nothing when it answers after all`() = rigged {
        chooses("a")
        waits(1_000)

        controller.disconnect()
        waits(1_000)
        answers()

        assertEquals(emptyList<String>(), played)
    }

    @Test
    fun `a TV that fails says so, plays nothing, and the next try plays the item once`() = rigged {
        chooses("a")
        waits(8_000)

        playback.nearbyFails(slowTv, "❌ Slow TV: could not reach Slow TV")
        waits(1_000)
        assertEquals("❌ Slow TV: could not reach Slow TV", controller.problem.value)
        assertEquals(emptyList<String>(), played)

        chooses("a")
        waits(8_000)
        answers()
        assertEquals(listOf("a"), played)
    }

    @Test
    fun `a TV that fails is said once with its own words, and Try again sends the same item`() = rigged {
        chooses("a")
        waits(8_000)
        playback.nearbyFails(slowTv, "❌ Slow TV: could not reach Slow TV")
        waits(1_000)

        val problem = starts.toSay.value!!
        assertEquals("❌ Slow TV: could not reach Slow TV", problem.said)
        assertEquals("the device chosen before is still the chosen one", 0, phoneSelected)
        assertTrue(starts.take(problem))

        controller.sends.tryAgain(problem)
        waits(1_000)
        assertEquals(listOf("Connecting to Slow TV"), shown)
        answers()
        assertEquals(listOf("a"), played)
        assertEquals(1, phoneSelected)
        assertNull(starts.toSay.value)
    }

    @Test
    fun `Try again on an older message still sends that item to that TV`() = rigged {
        chooses("a")
        playback.nearbyFails(slowTv, "❌ Slow TV: could not reach Slow TV")
        waits(1_000)
        val problem = starts.toSay.value!!
        chooses("b", on = otherTv)

        controller.sends.tryAgain(problem)
        waits(1_000)
        assertEquals(listOf("Connecting to Slow TV"), shown)
        answers()
        assertEquals(listOf("a"), played)

        answers(otherTv)
        assertEquals("the other TV was given up, with its item", listOf("a"), played)
    }

    @Test
    fun `two TVs that failed one after the other each get their own item from their own message`() = rigged {
        chooses("a")
        playback.nearbyFails(slowTv, "❌ Slow TV: could not reach Slow TV")
        waits(1_000)
        val first = starts.toSay.value!!
        chooses("b", on = otherTv)
        playback.nearbyFails(otherTv, "❌ Other TV: could not reach Other TV")
        waits(1_000)
        val second = starts.toSay.value!!

        controller.sends.tryAgain(first)
        waits(1_000)
        assertEquals("over DLNA, as it was chosen", slowTv, playback.nearbyConnects.last().first)
        answers()
        assertEquals(listOf("a"), played)

        controller.sends.tryAgain(second)
        waits(1_000)
        answers(otherTv)
        assertEquals(listOf("a", "b"), played)
    }

    @Test
    fun `an older message of the same TV sends what was chosen for it since`() = rigged {
        chooses("a")
        playback.nearbyFails(slowTv, "❌ Slow TV: could not reach Slow TV")
        waits(1_000)
        val older = starts.toSay.value!!
        chooses("b")
        playback.nearbyFails(slowTv, "❌ Slow TV: could not reach Slow TV")
        waits(1_000)

        controller.sends.tryAgain(older)
        waits(1_000)
        answers()

        assertEquals(listOf("b"), played)
    }

    @Test
    fun `an item that comes after a tap without one is asked for afresh`() = rigged {
        controller.connect(slowTv)
        waits(1_000)
        chooses("a")
        answers()

        assertEquals(listOf(true, false), playback.nearbyConnects.map { it.third })
        assertEquals(listOf("a"), played)
    }

    @Test
    fun `what the TV from before says meanwhile does not end the wait for the new one`() = rigged {
        chooses("a")
        waits(1_000)

        playback.nearbyProblemFlow.value = "⏹️ It stopped on Other TV. Press play to go on from there."
        answers()

        assertEquals(listOf("a"), played)
    }

    @Test
    fun `anything newer that is chosen while the TV connects gives it up`() {
        val newer = mapOf<String, Rig.() -> Unit>(
            "something played on the phone" to { playsAskedFor.value++ },
            "a home device" to { homeDevicePicks.value++ },
            "this phone" to { controller.giveUp("this phone was chosen") },
            "a TV from the system's Cast button" to { playback.castDeviceFlow.value = "Living Room" },
        )
        newer.forEach { (what, choose) ->
            rigged {
                chooses("a")
                waits(1_000)
                val before = playback.nearbyAbandons.size

                choose()
                waits(1_000)
                assertEquals("$what: the attempt is given up", before + 1, playback.nearbyAbandons.size)

                answers()
                assertEquals("$what: nothing plays on the slow TV", emptyList<String>(), played)
            }
        }
    }

    @Test
    fun `a Totum TV that needs fifteen seconds to come plays the chosen item once`() = rigged {
        chooses("a", on = totumTv)
        waits(15_000)
        assertEquals(emptyList<String>(), played)

        answers(totumTv)
        waits(60_000)

        assertEquals(listOf("a"), played)
    }

    @Test
    fun `an item whose address only its play handle knows is sent as well`() = rigged {
        val film = PlayableItem(
            film("a").copy(mediaUrl = null),
            PlayHandle.Video(HttpUrl.of("https://example.com/watch/a")),
        )

        controller.connect(totumTv, film)
        waits(1_000)
        answers(totumTv)

        assertEquals(listOf("a"), played)
    }

    @Test
    fun `a Totum TV that is found and does not come says why, and plays nothing`() = rigged {
        val why = "❌ Totum TV: it does not answer. Open Totum TV on the TV, and try again"
        chooses("a", on = totumTv)
        waits(4_000)

        playback.nearbyFails(totumTv, why)
        waits(60_000)

        assertEquals(why, controller.problem.value)
        assertEquals(emptyList<String>(), played)
    }

    @Test
    fun `a Totum TV gets nothing when another item or another TV was chosen meanwhile`() = rigged {
        chooses("a", on = totumTv)
        waits(1_000)
        chooses("b", on = totumTv)
        waits(1_000)
        chooses("c", on = otherTv)

        answers(otherTv)
        answers(totumTv)

        assertEquals(listOf("c"), played)
    }

    @Test
    fun `an item waits while the PIN of a new Totum TV is typed, and then for the TV itself`() = rigged {
        pairedTvs.forget("tv-1")
        chooses("a", on = totumTv)
        waits(90_000)
        assertEquals("nothing is sent before the PIN", 0, playback.nearbyConnects.size)

        controller.submitPin("246810")
        waits(15_000)
        assertEquals(1, playback.nearbyConnects.size)
        assertEquals(emptyList<String>(), played)
        answers(totumTv)

        assertEquals(listOf("a"), played)
    }

    @Test
    fun `an item waits while it is asked whose TV it is, and plays whatever is answered`() {
        listOf(StayChoice.MINE, StayChoice.VISIT, null).forEach { choice ->
            rigged {
                pairedTvs.keep("tv-1", "a secret")
                chooses("a", on = totumTv)
                waits(90_000)
                assertEquals("nothing is sent before", 0, playback.nearbyConnects.size)

                controller.answerWhoseTv(choice)
                waits(1_000)
                answers(totumTv)

                assertEquals("$choice", listOf("a"), played)
            }
        }
    }

    @Test
    fun `a wrong PIN and then the right one play the item once`() = rigged {
        pairedTvs.forget("tv-1")
        chooses("a", on = totumTv)

        controller.submitPin("111111")
        waits(1_000)
        assertTrue(controller.pairingState.value is NearbyPairingUiState.Failed)
        assertEquals("it still waits", true, controller.itemOnItsWay)
        controller.retryPairing()
        waits(1_000)
        controller.submitPin("246810")
        waits(1_000)
        answers(totumTv)
        waits(60_000)

        assertEquals(1, playback.nearbyConnects.size)
        assertEquals(listOf("a"), played)
    }

    @Test
    fun `cancel in the strip while a PIN is asked for lets go of the item, whatever is typed after it`() = rigged {
        pairedTvs.forget("tv-1")
        chooses("a", on = totumTv)
        assertEquals(listOf("Connecting to Totum TV"), shown)
        assertEquals(true, controller.itemOnItsWay)

        cancelsInTheStrip()
        assertNull("the dialog goes with it", controller.pairingState.value)
        controller.submitPin("246810")
        waits(60_000)

        assertEquals(0, playback.nearbyConnects.size)
        assertEquals(emptyList<String>(), played)
    }

    @Test
    fun `closing the PIN dialog lets go of the item and of the strip`() = rigged {
        pairedTvs.forget("tv-1")
        chooses("a", on = totumTv)

        controller.cancelPairing()
        waits(1_000)

        assertEquals(emptyList<String>(), shown)
        assertEquals(false, controller.itemOnItsWay)
    }

    @Test
    fun `anything newer that is chosen while a PIN is asked for closes the dialog, and wins`() {
        val newer = mapOf<String, Rig.() -> Unit>(
            "something played on the phone" to { playsAskedFor.value++ },
            "a home device" to { homeDevicePicks.value++ },
            "this phone" to { controller.giveUp("this phone was chosen") },
            "another TV" to { chooses("b", on = otherTv) },
        )
        newer.forEach { (what, choose) ->
            rigged {
                pairedTvs.forget("tv-1")
                chooses("a", on = totumTv)
                assertTrue(what, controller.pairingState.value is NearbyPairingUiState.AwaitingPin)

                choose()
                waits(1_000)

                assertNull(what, controller.pairingState.value)
                assertEquals(what, 0, playback.nearbyConnects.count { it.first == totumTv })
            }
        }
    }

    @Test
    fun `Try again on a TV that forgot this phone asks for its PIN and then sends the same item`() = rigged {
        chooses("a", on = totumTv)
        pairedTvs.forget("tv-1")
        playback.nearbyFails(totumTv, "❌ Totum TV: this phone is not paired with it")
        waits(1_000)

        controller.sends.tryAgain(starts.toSay.value!!)
        waits(1_000)
        assertTrue(controller.pairingState.value is NearbyPairingUiState.AwaitingPin)
        controller.submitPin("246810")
        waits(1_000)
        answers(totumTv)

        assertEquals(listOf("a"), played)
    }

    @Test
    fun `another TV chosen while the first connects gets its own item only`() = rigged {
        chooses("a")
        waits(1_000)
        chooses("b", on = otherTv)

        answers(otherTv)
        answers(slowTv)

        assertEquals(listOf("b"), played)
    }

    @Test
    fun `an answer of the first TV that was already on its way does not take the item from the second`() = rigged {
        chooses("a")
        waits(1_000)
        chooses("b", on = otherTv)

        answers(slowTv)
        assertEquals("neither item goes to the first TV", emptyList<String>(), played)
        assertEquals(listOf("Connecting to Other TV"), shown)

        answers(otherTv)
        assertEquals(listOf("b"), played)
    }

    @Test
    fun `nor does the answer of a TV that was given up two choices ago`() = rigged {
        chooses("a")
        chooses("b", on = otherTv)
        chooses("c", on = tv("Third TV"))

        answers(slowTv)
        answers(otherTv)
        answers(tv("Third TV"))

        assertEquals(listOf("c"), played)
    }

    @Test
    fun `tapping the slow TV again while it connects keeps the item that waits for it`() = rigged {
        chooses("a")
        waits(1_000)

        controller.connect(slowTv)
        waits(1_000)
        answers()

        assertEquals(listOf("a"), played)
        assertEquals("the item from before is not asked for", false, playback.nearbyConnects.last().third)
    }

    @Test
    fun `a slow TV with two ways to connect keeps the item too when it is tapped and chosen again`() = rigged {
        val bothWays = slowTv.copy(alternatives = listOf(tv("Slow TV, the other way")))
        chooses("a", on = bothWays)
        controller.chooseProtocol(slowTv)
        waits(1_000)

        controller.connect(bothWays)
        controller.chooseProtocol(slowTv)
        waits(1_000)
        answers()

        assertEquals(listOf("a"), played)
        assertEquals("the item from before is not asked for", false, playback.nearbyConnects.last().third)
    }

    @Test
    fun `an item that waits for the Chromecast way of such a TV is kept as well`() = rigged {
        val byCast = slowTv.copy(
            id = "cc-Slow TV",
            protocol = DiscoveredProtocol.CHROMECAST,
            routeId = "route-Slow TV",
            alternatives = listOf(slowTv),
        )
        chooses("a", on = byCast)
        controller.chooseProtocol(byCast)
        waits(1_000)

        controller.connect(byCast)
        waits(1_000)
        controller.chooseProtocol(byCast)
        waits(1_000)
        theChromecastConnects("Slow TV")

        assertEquals(listOf("a"), played)
    }

    private fun aRunFrom(id: String): PhoneRun {
        val items = listOf("a", "b", "c").map { film(it).toPlayableOrNull()!! }
        return PhoneRun(items, items.single { it.item.id.value == id }, group = null)
    }

    @Test
    fun `all that was chosen with an item plays, from that item, also when the TV failed at first`() = rigged {
        val run = aRunFrom("b")
        controller.connect(slowTv, run.start, run)
        waits(1_000)
        playback.nearbyFails(slowTv, "❌ Slow TV: could not reach Slow TV")
        waits(1_000)
        controller.sends.tryAgain(starts.toSay.value!!)
        waits(1_000)
        answers()

        assertEquals(listOf(listOf("a", "b", "c") to "b"), playedRuns)
        assertEquals(emptyList<String>(), played)
    }

    @Test
    fun `an item chosen after such a run for the same slow TV plays alone`() = rigged {
        val run = aRunFrom("b")
        controller.connect(slowTv, run.start, run)
        waits(1_000)
        chooses("b")
        answers()

        assertEquals(listOf("b"), played)
        assertEquals(emptyList<Pair<List<String>, String>>(), playedRuns)
    }

    @Test
    fun `an item is on its way only while one was chosen and has not been handed over`() = rigged {
        assertEquals(false, controller.itemOnItsWay)
        controller.connect(otherTv)
        waits(1_000)
        assertEquals("only a device was chosen", false, controller.itemOnItsWay)

        chooses("a")
        assertEquals(true, controller.itemOnItsWay)

        answers()
        waits(60_000)
        assertEquals(listOf("a"), played)
        assertEquals(false, controller.itemOnItsWay)
    }
}

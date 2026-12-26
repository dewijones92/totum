package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetStartTimes
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files

class TargetDeckStartTimesTest {

    @Volatile
    private var now = 1_000_000L

    @Volatile
    private var lookUpMs = 0L
    private val recording = RecordingPlayer()
    private val dir = Files.createTempDirectory("deck-start-times").toFile()
    private val file = dir.resolve("target-bar.json")

    private val slowToLoad = object : TargetPlayer by recording {
        override fun play(request: PlayRequest) {
            now += 400
            recording.positionMs = 0
            recording.play(request)
        }
    }

    private val slowToLink = object : TargetLink {
        override val sinkWaitMs = 50L
        override suspend fun connect(): String {
            now += 200
            return "bar-sink"
        }
        override suspend fun release() = Unit
    }

    private fun deck(kind: TargetKind = TargetKind.SPEAKER) = TargetDeck(
        Target("bar", "LG soundbar", kind),
        slowToLoad,
        slowToLink,
        TargetSounds { item, _ ->
            if (lookUpMs > 0) now += lookUpMs
            "https://sound/${item.item.id.value}"
        },
        file,
        clock = { now },
    )

    private fun send(vararg ids: String) =
        TargetQueueRequest(ids.map(::youtubeItem), QueueMode.REPLACE, from = Requester("dewi", "Dewi's phone"))

    private suspend fun TargetDeck.startAfterWaiting(ms: Long, vararg ids: String) {
        accept(send(*ids))
        now += ms
        startPending()
    }

    @Test
    fun `a start says where its time went, once the item is heard`() = runBlocking {
        val deck = deck()

        deck.startAfterWaiting(100, "aaaaaaaaaaa")
        assertNull("nothing is heard yet", deck.state().lastStart)
        now += 600
        recording.positionMs = 250

        val times = TargetStartTimes(
            "aaaaaaaaaaa",
            sentAtMs = now - 600,
            queuedMs = 100,
            linkMs = 200,
            sinkWaitMs = 50,
            resolveMs = 200,
            resolveWaitedMs = 0,
            loadMs = 400,
            totalMs = 700,
            firstPlaceMs = 600,
        )
        assertEquals(times, deck.state().lastStart)
        now += 5_000
        assertEquals("a later place does not change it", times, deck.state().lastStart)
    }

    @Test
    fun `the next item on a linked device has its own times, with no link in them`() = runBlocking {
        val deck = deck()
        deck.startAfterWaiting(0, "aaaaaaaaaaa", "bbbbbbbbbbb")
        lookUpMs = 300

        deck.control(TargetControl(TargetAction.NEXT))
        now += 700
        recording.positionMs = 100

        val sentAtMs = now - 700
        assertEquals(
            TargetStartTimes(
                "bbbbbbbbbbb",
                sentAtMs,
                resolveMs = 300,
                resolveWaitedMs = 300,
                loadMs = 400,
                totalMs = 700,
                firstPlaceMs = 700,
            ),
            deck.state().lastStart,
        )
    }

    @Test
    fun `a start that follows by itself does not repeat the link time of the one before it`() {
        val times = DeckStartTimes("bar", clock = { now })
        times.linked(5_000, 100)
        times.begin(acceptedAtMs = null)
        times.loaded("aaaaaaaaaaa", 0, 10)

        times.begin(acceptedAtMs = null)
        times.loaded("bbbbbbbbbbb", 0, 10)
        times.saysItPlays("bbbbbbbbbbb")

        assertEquals(0L, times.state()?.linkMs)
        assertEquals(0L, times.state()?.sinkWaitMs)
        assertEquals(0L, times.state()?.totalMs)
    }

    @Test
    fun `a TV that says it plays is believed before its place moves`() = runBlocking {
        val deck = deck(TargetKind.TV)
        deck.startAfterWaiting(0, "aaaaaaaaaaa")
        now += 900
        recording.playsNow = true

        deck.deviceSays(true)

        assertEquals(900L, deck.state().lastStart?.firstPlaceMs)
    }

    @Test
    fun `a start nobody hears within a minute is told without a first place`() = runBlocking {
        val deck = deck()
        deck.startAfterWaiting(0, "aaaaaaaaaaa")

        now += 60_000

        val times = checkNotNull(deck.state().lastStart)
        assertNull(times.firstPlaceMs)
        assertEquals(400L, times.loadMs)
    }

    @Test
    fun `the times are not kept in the saved queue`() = runBlocking {
        val deck = deck()
        deck.startAfterWaiting(0, "aaaaaaaaaaa")
        recording.positionMs = 250
        checkNotNull(deck.state().lastStart)

        deck.control(TargetControl(TargetAction.PAUSE))

        assertFalse("lastStart" in file.readText())
    }
}

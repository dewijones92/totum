package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.RepeatMode
import com.dewijones92.totum.data.targets.SleepKind
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetSleepAsk
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files

class TargetDeckMakesTheNextReadyTest {

    private class Receiver : TargetPlayer, MakesTheNextReady {
        val played = mutableListOf<PlayRequest>()
        var ready: PlayRequest? = null
        override var positionMs: Long? = 0
        override val durationMs: Long = LENGTH_MS

        override fun makeReady(request: PlayRequest) {
            ready = request
        }

        override fun forgetWhatIsReady(why: String) {
            ready = null
        }

        override fun play(request: PlayRequest) {
            played += request
            positionMs = request.startAtMs
        }

        override fun pause(paused: Boolean) = Unit
        override fun seek(positionMs: Long) = Unit
        override fun volume(percent: Int) = Unit
        override val volumePercent: Int? = null
        override fun stop() = Unit
        override var onEnded: (failed: Boolean) -> Unit = {}
    }

    private val receiver = Receiver()
    private val lookedUp = mutableListOf<String>()
    private var breaksFor = 0
    private var now = 1_000_000L
    private val sounds = object : TargetSounds {
        override suspend fun urlFor(item: PlayableItem, picture: Boolean): String {
            lookedUp += item.item.id.value
            check(lookedUp.size > breaksFor || item.item.id.value == "a") { "no answer just now" }
            return "https://sound/${item.item.id.value}"
        }
    }
    private val deck = TargetDeck(
        speaker(),
        receiver,
        ConnectingLink(),
        sounds,
        Files.createTempDirectory("deck-next").toFile().resolve("bar.json"),
        clock = { now },
        scope = CoroutineScope(Dispatchers.Unconfined),
    )

    private suspend fun plays(vararg ids: String) {
        deck.enqueue(TargetQueueRequest(ids.map { podcastItem(it) }, QueueMode.REPLACE))
    }

    private suspend fun isAt(positionMs: Long): String? {
        now += positionMs - (receiver.positionMs ?: 0)
        receiver.positionMs = positionMs
        deck.watch()
        return receiver.ready?.itemId
    }

    private suspend fun edit(edit: QueueEdit) {
        deck.control(TargetControl(TargetAction.EDIT, edit = edit, playingId = "a"))
    }

    @Test
    fun `the one that follows is looked up and made ready near the end, and looked up only once`() = runBlocking {
        plays("a", "b", "c")
        assertNull("far from the end nothing is asked for", isAt(LENGTH_MS - 80_000))
        assertEquals(listOf("a"), lookedUp)

        assertEquals("b", isAt(LENGTH_MS - 70_000))
        isAt(LENGTH_MS - 5_000)
        now += 5_000
        val ready = receiver.ready
        deck.ended(failed = false)

        assertEquals(listOf("a", "b"), lookedUp)
        assertEquals("what plays is what was made ready", ready, receiver.played.last())
    }

    @Test
    fun `what is decided late is obeyed`() = runBlocking {
        plays("a", "b", "c", "d")
        assertEquals("b", isAt(LENGTH_MS - 60_000))

        edit(QueueEdit.Remove(listOf("b")))
        assertEquals("the queue changed", "c", isAt(LENGTH_MS - 55_000))

        deck.control(TargetControl(TargetAction.REPEAT, repeat = RepeatMode.ONE))
        assertNull("the same one again", isAt(LENGTH_MS - 50_000))
        deck.control(TargetControl(TargetAction.REPEAT, repeat = RepeatMode.OFF))
        assertEquals("c", isAt(LENGTH_MS - 45_000))

        val afterThis = TargetSleepAsk(SleepKind.AFTER_ITEMS, itemIds = listOf("a"))
        deck.control(TargetControl(TargetAction.SLEEP, sleep = afterThis))
        assertNull("it sleeps after this one", isAt(LENGTH_MS - 40_000))
        deck.control(TargetControl(TargetAction.SLEEP, sleep = TargetSleepAsk(SleepKind.OFF)))
        assertEquals("c", isAt(LENGTH_MS - 35_000))

        edit(QueueEdit.Remove(listOf("c", "d")))
        assertNull("nothing follows", isAt(LENGTH_MS - 30_000))
    }

    @Test
    fun `it is asked for with the settings of now`() = runBlocking {
        plays("a", "b")
        isAt(LENGTH_MS - 60_000)
        assertEquals(false, receiver.ready?.sound?.skipSilence)

        deck.control(TargetControl(TargetAction.SOUND, sound = SoundSettings(skipSilence = true)))
        isAt(LENGTH_MS - 50_000)

        assertEquals(true, receiver.ready?.sound?.skipSilence)
        assertEquals("the address is still good", 1, lookedUp.count { it == "b" })
    }

    @Test
    fun `trouble when it is looked up early is no reason to pass it over`() = runBlocking {
        breaksFor = 2
        plays("a", "b", "c")
        assertNull(isAt(LENGTH_MS - 60_000))
        assertNull("and it is not asked for at every look", isAt(LENGTH_MS - 55_000))

        now += 55_000
        deck.ended(failed = false)

        assertEquals(listOf("a", "b", "b"), lookedUp)
        assertEquals("b", receiver.played.last().itemId)
    }

    private companion object {
        const val LENGTH_MS = 600_000L
    }
}

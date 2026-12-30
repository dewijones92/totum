package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.cli.serve.power.OffAnswer
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TroubleKind
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files

class TargetDeckStaleProblemTest {

    private val stepDownNote = "📉 LG TV's picture kept stalling, so it is now sent at 720p"

    private class NoticePlayer : TargetPlayer {
        var note: String? = null
        override val notice: String? get() = note
        override fun play(request: PlayRequest) {
            note = null
        }
        override fun pause(paused: Boolean) = Unit
        override fun seek(positionMs: Long) = Unit
        override fun volume(percent: Int) = Unit
        override val volumePercent: Int? = null
        override fun stop() = Unit
        override val positionMs: Long? = 1_000
        override val durationMs: Long? = 600_000
        override var onEnded: (failed: Boolean) -> Unit = {}
    }

    private class SwitchableLink(var sink: String? = "tv") : TargetLink {
        override suspend fun connect(): String? = sink
        override suspend fun release() = Unit
        override val canSwitchOff: Boolean = true
        override suspend fun switchOff(): OffAnswer = OffAnswer.Off
    }

    private val player = NoticePlayer()
    private val link = SwitchableLink()
    private val dir = Files.createTempDirectory("deck-stale").toFile()
    private val refused = mutableSetOf<String>()
    private val sounds = object : TargetSounds {
        override suspend fun urlFor(item: PlayableItem, picture: Boolean): String? =
            "https://sound/${item.item.id.value}".takeUnless { item.item.id.value in refused }
    }

    private fun deck() = TargetDeck(
        Target("lg-tv", "LG TV", TargetKind.TV),
        player,
        link,
        sounds,
        dir.resolve("lg-tv.json"),
    )

    private suspend fun TargetDeck.playing(vararg ids: String) {
        enqueue(TargetQueueRequest(ids.map { podcastItem(it) }, QueueMode.REPLACE))
    }

    @Test
    fun `a step-down note shows while its item plays and while it is paused`() = runBlocking {
        val deck = deck()
        deck.playing("a")
        player.note = stepDownNote

        assertEquals(stepDownNote, deck.state().problem)
        deck.control(TargetControl(TargetAction.PAUSE))
        assertEquals(stepDownNote, deck.state().problem)
    }

    @Test
    fun `a step-down note is gone once its item has ended and the deck handed the TV back`() = runBlocking {
        val deck = deck()
        deck.playing("a")
        player.note = stepDownNote

        deck.ended(failed = false)

        assertNull("the item ended: ${deck.state().problem}", deck.state().problem)
    }

    @Test
    fun `a step-down note is gone once its item is removed from the queue`() = runBlocking {
        val deck = deck()
        deck.playing("a")
        player.note = stepDownNote
        deck.control(TargetControl(TargetAction.PAUSE))

        deck.control(TargetControl(TargetAction.REMOVE, index = 0))

        assertEquals(-1, deck.state().at)
        assertNull("the item was removed: ${deck.state().problem}", deck.state().problem)
    }

    @Test
    fun `a step-down note is gone once the TV is switched off`() = runBlocking {
        val deck = deck()
        deck.playing("a")
        player.note = stepDownNote

        deck.control(TargetControl(TargetAction.SWITCH_OFF))

        assertNull("the TV was switched off: ${deck.state().problem}", deck.state().problem)
    }

    @Test
    fun `a problem about a target that cannot be reached is not an item problem and stays`() = runBlocking {
        link.sink = null
        val deck = deck()
        deck.playing("a")

        val state = deck.state()

        assertEquals(TroubleKind.NOT_CONNECTED, state.trouble?.kind)
        assertNotNull(state.problem)
    }

    @Test
    fun `a problem about an item is gone once that item is removed from the queue`() = runBlocking {
        refused += "a"
        val deck = deck()
        deck.playing("a", "b")
        assertEquals(TroubleKind.COULD_NOT_PLAY, deck.state().trouble?.kind)

        deck.control(TargetControl(TargetAction.REMOVE, index = 0))

        assertNull("its item left the queue: ${deck.state().trouble}", deck.state().trouble)
        assertNull(deck.state().problem)
    }

    @Test
    fun `a problem about an item that is still queued stays when another item is removed`() = runBlocking {
        refused += "a"
        val deck = deck()
        deck.playing("a", "b", "c")

        deck.control(TargetControl(TargetAction.REMOVE, index = 2))

        assertEquals(TroubleKind.COULD_NOT_PLAY, deck.state().trouble?.kind)
    }
}

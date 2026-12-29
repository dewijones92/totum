package com.dewijones92.totum.playback.cast

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TheNextOneWaitsBehindItTest {

    private val asked = mutableListOf<String>()
    private val refused = mutableListOf<NearbyRefusal>()
    private val control = FakeCastControl()
    private val player = bridge(
        ready = MakesReady(forgets = { asked += "none" }, makes = { item, _ -> asked += item.id }),
        onRefused = { refused += it },
    )
    private val two = FakeItem("two", "Two", startAtMs = 7_000)

    private fun playsNearItsEnd() {
        player.attach(control)
        player.playsFromTheApp("one")
        control.hears(player, positionMs = 119_000)
        asked.clear()
    }

    private fun current() = player.snapshot().let { it.items[it.index].id }

    @Test
    fun `it goes on by itself, from the place of the next one, and says so once`() {
        playsNearItsEnd()
        player.addNext(listOf(two))
        control.onEnded(false)

        assertEquals(listOf("one", "two"), control.loads)
        assertEquals(7_000L, control.whole.last().startAtMs)
        val told = player.nextSnapshot()
        assertEquals("two" to 7_000L, told.items[told.index].id to told.crossedAtMs)
        assertEquals("the queue would take an end as its own turn", Player.STATE_BUFFERING, told.playbackState)
        assertNull(player.nextSnapshot().crossedAtMs)

        player.removeItems(0, 1)
        assertEquals("two", current())
        assertEquals("the one before is dropped, and nothing is sent again", listOf("one", "two"), control.loads)
    }

    @Test
    fun `it is asked to be ready at each look, and left alone while it is on its way there`() {
        playsNearItsEnd()
        player.addNext(listOf(two))
        control.hears(player, positionMs = 119_500)
        assertEquals("a setting can have changed since", listOf("two", "two"), asked)

        asked.clear()
        control.onLoad = {
            player.pollOnce()
            player.removeItems(0, 1)
        }
        control.onEnded(false)
        assertEquals("it would be thrown away before it is used", emptyList<String>(), asked)

        control.hears(player, positionMs = 8_000)
        assertEquals(listOf("none"), asked)
    }

    @Test
    fun `one that was taken back does not play, and is not kept ready`() {
        playsNearItsEnd()
        player.addNext(listOf(two))
        player.removeItems(1, 2)
        control.onEnded(false)

        assertEquals(listOf("two", "none"), asked.take(2))
        assertEquals(listOf("one"), control.loads)
        assertEquals(Player.STATE_ENDED, player.snapshot().playbackState)
    }

    @Test
    fun `after a failure or a stop far from the end, the queue decides what plays`() {
        playsNearItsEnd()
        player.addNext(listOf(two))
        control.onEnded(true)
        assertEquals(listOf("one") to listOf("one"), control.loads to refused.map { it.mediaId })

        val stopped = FakeCastControl()
        val other = bridge()
        other.attach(stopped)
        other.playsFromTheApp("one")
        stopped.hears(other, positionMs = 60_000)
        other.addNext(listOf(two))
        stopped.onEnded(false)
        assertEquals("it was stopped there", listOf("one"), stopped.loads)
    }

    @Test
    fun `a jump to the next one starts at its own place`() {
        playsNearItsEnd()
        player.addNext(listOf(two))
        player.seek(1, null)

        assertEquals("two" to 7_000L, current() to control.whole.last().startAtMs)
    }

    @Test
    fun `nothing stays ready after a stop or when the device is let go`() {
        val ends = listOf<CastControlBridge<FakeItem>.() -> Unit>({ stop() }, { detach() }, { control.onLost("gone") })
        ends.forEach { end ->
            playsNearItsEnd()
            player.addNext(listOf(two))
            player.end()
            assertEquals("none", asked.last())
        }
    }
}

package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Breadcrumbs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnheardFetchesTest {

    private var clock = 100_000L
    private val unheard = UnheardFetches { clock }

    private fun after(ms: Long, bytes: Long): String? {
        clock += ms
        return unheard.fetched(bytes)
    }

    @Test
    fun `a device that fetches and says nothing for 20 s is written down, then once a minute`() {
        assertNull(after(19_000L, bytes = 1_000L))
        val line = after(1_000L, bytes = 5_000L)

        assertTrue(line, line!!.contains("4000 bytes") && line.contains("20000ms"))
        assertNull(after(5_000L, bytes = 6_000L))
        assertNotNull(after(55_000L, bytes = 9_000L))
    }

    @Test
    fun `an answer ends it, an old answer does not, and no new bytes are no news`() {
        unheard.heard(clock - 1L)
        clock += 25_000L
        assertNull(unheard.fetched(0L))
        assertNotNull(unheard.fetched(10L))

        unheard.heard(clock)
        assertNull(after(19_000L, bytes = 20L))
        assertNotNull("told at once when it happens again", after(1_000L, bytes = 30L))
    }

    @Test
    fun `the bridge says in what state it does not listen, and only for the item it has`() {
        Breadcrumbs.clear()
        val control = FakeCastControl(now = { clock })
        val player = bridge(now = { clock })
        player.attach(control)
        player.playsFromTheApp("film")
        control.hears(player, positionMs = 119_000L)
        control.onEnded(false)
        clock += 30_000L

        player.fetched("another", bytes = 500L)
        assertEquals(emptyList<String>(), told())
        player.fetched("film", bytes = 700L)

        assertEquals(1, told().size)
        assertTrue(told().single(), told().single().contains("[item=film prepared=true waiting=false over=true]"))
    }

    private fun told(): List<String> = Breadcrumbs.snapshot().map { it.message }.filter { "may play while" in it }
}

package com.dewijones92.totum.queue

import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.settings.InMemoryAppPreferences
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlacementChooserTest {

    private val prefs = InMemoryAppPreferences()
    private val chooser = PlacementChooser(prefs)

    @Test
    fun `a fresh install starts out remembering now`() {
        assertEquals(PlayPlacement.NOW, chooser.remembered)
    }

    @Test
    fun `an ask is shown with the last choice and plays nothing until one is picked`() =
        runTest(UnconfinedTestDispatcher()) {
            prefs.setPlayPlacement(PlayPlacement.END)
            val shown = mutableListOf<PlacementChooser.Ask>()
            val collecting = launch { chooser.asks.toList(shown) }
            val went = mutableListOf<PlayPlacement>()

            chooser.ask("artist play top songs", "An artist", count = 5) { went += it }

            assertEquals(1, shown.size)
            assertEquals(PlayPlacement.END, shown.single().remembered)
            assertEquals("An artist", shown.single().title)
            assertEquals(5, shown.single().count)
            assertFalse(shown.single().shuffles)
            assertTrue(went.isEmpty())
            collecting.cancel()
        }

    @Test
    fun `picking goes through with that placement and is remembered for next time`() =
        runTest(UnconfinedTestDispatcher()) {
            val shown = mutableListOf<PlacementChooser.Ask>()
            val collecting = launch { chooser.asks.toList(shown) }
            val went = mutableListOf<PlayPlacement>()
            chooser.ask("album play", "An album") { went += it }

            chooser.choose(shown.single(), PlayPlacement.AFTER_CURRENT)

            assertEquals(listOf(PlayPlacement.AFTER_CURRENT), went)
            assertEquals(PlayPlacement.AFTER_CURRENT, chooser.remembered)
            assertEquals(PlayPlacement.AFTER_CURRENT, prefs.settings.value.playPlacement)
            collecting.cancel()
        }

    @Test
    fun `a shuffle ask hands over the random starts tick with the placement`() =
        runTest(UnconfinedTestDispatcher()) {
            val shown = mutableListOf<PlacementChooser.Ask>()
            val collecting = launch { chooser.asks.toList(shown) }
            var got: Pair<PlayPlacement, Boolean>? = null
            chooser.askToShuffle("shuffle all", "A podcast") { placement, random -> got = placement to random }

            assertTrue(shown.single().shuffles)
            chooser.choose(shown.single(), PlayPlacement.END, randomStarts = true)

            assertEquals(PlayPlacement.END to true, got)
            collecting.cancel()
        }

    @Test
    fun `cancelling plays nothing and leaves the remembered choice alone`() =
        runTest(UnconfinedTestDispatcher()) {
            prefs.setPlayPlacement(PlayPlacement.AFTER_CURRENT)
            val shown = mutableListOf<PlacementChooser.Ask>()
            val collecting = launch { chooser.asks.toList(shown) }
            val went = mutableListOf<PlayPlacement>()
            chooser.ask("playlist play all", "A playlist") { went += it }

            chooser.dismissed(shown.single())

            assertTrue(went.isEmpty())
            assertEquals(PlayPlacement.AFTER_CURRENT, chooser.remembered)
            collecting.cancel()
        }

    @Test
    fun `with no chooser on screen a tap still does something, as last chosen`() {
        prefs.setPlayPlacement(PlayPlacement.END)
        val went = mutableListOf<PlayPlacement>()

        chooser.ask("pinned row tap", "A pin") { went += it }

        assertEquals(listOf(PlayPlacement.END), went)
    }

    @Test
    fun `each pick replaces the previous one`() = runTest(UnconfinedTestDispatcher()) {
        val shown = mutableListOf<PlacementChooser.Ask>()
        val collecting = launch { chooser.asks.toList(shown) }
        repeat(3) { chooser.ask("album play", "An album") {} }

        chooser.choose(shown[0], PlayPlacement.END)
        chooser.choose(shown[1], PlayPlacement.AFTER_CURRENT)
        chooser.choose(shown[2], PlayPlacement.NOW)

        assertEquals(PlayPlacement.NOW, chooser.remembered)
        collecting.cancel()
    }

    @Test
    fun `a stored name that no longer exists falls back to now`() {
        assertEquals(PlayPlacement.NOW, PlayPlacement.fromStored("SOMETHING_RETIRED"))
        assertEquals(PlayPlacement.NOW, PlayPlacement.fromStored(null))
        PlayPlacement.entries.forEach { assertEquals(it, PlayPlacement.fromStored(it.name)) }
    }
}

package com.dewijones92.totum.queue

import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.data.radio.RadioVariety
import com.dewijones92.totum.settings.InMemoryAppPreferences
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    fun `a shuffle of a source with shorts offers the shorts choice and hands over all three answers`() =
        runTest(UnconfinedTestDispatcher()) {
            val shown = mutableListOf<PlacementChooser.Ask>()
            val collecting = launch { chooser.asks.toList(shown) }
            var got: Triple<PlayPlacement, Boolean, Boolean>? = null
            chooser.askToShuffleWithShorts("shuffle all", "A channel") { placement, random, shorts ->
                got = Triple(placement, random, shorts)
            }

            assertTrue(shown.single().shuffles)
            assertTrue(shown.single().offersShorts)
            chooser.choose(shown.single(), PlayPlacement.NOW, randomStarts = false, includeShorts = true)

            assertEquals(Triple(PlayPlacement.NOW, false, true), got)
            collecting.cancel()
        }

    @Test
    fun `the shorts tick is remembered for next time, ticked or unticked`() =
        runTest(UnconfinedTestDispatcher()) {
            val shown = mutableListOf<PlacementChooser.Ask>()
            val collecting = launch { chooser.asks.toList(shown) }
            assertFalse("a fresh install starts unticked", prefs.settings.value.shuffleIncludeShorts)
            chooser.askToShuffleWithShorts("shuffle all", "A channel") { _, _, _ -> }
            chooser.askToShuffleWithShorts("shuffle all", "A channel") { _, _, _ -> }

            chooser.choose(shown[0], PlayPlacement.NOW, randomStarts = false, includeShorts = true)
            assertTrue(prefs.settings.value.shuffleIncludeShorts)
            assertTrue(chooser.rememberedIncludeShorts)
            chooser.choose(shown[1], PlayPlacement.NOW, randomStarts = false, includeShorts = false)

            assertFalse(prefs.settings.value.shuffleIncludeShorts)
            assertFalse(chooser.rememberedIncludeShorts)
            collecting.cancel()
        }

    @Test
    fun `a pick from a dialog that offers no shorts tick leaves the remembered tick alone`() =
        runTest(UnconfinedTestDispatcher()) {
            prefs.setShuffleIncludeShorts(true)
            val shown = mutableListOf<PlacementChooser.Ask>()
            val collecting = launch { chooser.asks.toList(shown) }
            chooser.askToShuffle("artist shuffle", "An artist") { _, _ -> }
            chooser.ask("album play", "An album") {}

            chooser.choose(shown[0], PlayPlacement.END, randomStarts = true)
            chooser.choose(shown[1], PlayPlacement.END)

            assertTrue(prefs.settings.value.shuffleIncludeShorts)
            collecting.cancel()
        }

    @Test
    fun `cancelling a shorts dialog leaves the remembered tick alone`() = runTest(UnconfinedTestDispatcher()) {
        prefs.setShuffleIncludeShorts(true)
        val shown = mutableListOf<PlacementChooser.Ask>()
        val collecting = launch { chooser.asks.toList(shown) }
        chooser.askToShuffleWithShorts("shuffle all", "A channel") { _, _, _ -> }

        chooser.dismissed(shown.single())

        assertTrue(prefs.settings.value.shuffleIncludeShorts)
        collecting.cancel()
    }

    @Test
    fun `the random starts tick is remembered for next time, ticked or unticked`() =
        runTest(UnconfinedTestDispatcher()) {
            val shown = mutableListOf<PlacementChooser.Ask>()
            val collecting = launch { chooser.asks.toList(shown) }
            assertFalse("a fresh install starts unticked", prefs.settings.value.shuffleRandomStarts)
            chooser.askToShuffle("artist shuffle", "An artist") { _, _ -> }
            chooser.askToShuffleWithShorts("shuffle all", "A channel") { _, _, _ -> }
            chooser.askToShuffle("artist shuffle", "An artist") { _, _ -> }

            chooser.choose(shown[0], PlayPlacement.NOW, randomStarts = true)
            assertTrue(prefs.settings.value.shuffleRandomStarts)
            assertTrue(chooser.rememberedRandomStarts)
            chooser.choose(shown[1], PlayPlacement.NOW, randomStarts = false, includeShorts = false)
            assertFalse(prefs.settings.value.shuffleRandomStarts)
            chooser.choose(shown[2], PlayPlacement.NOW, randomStarts = true)

            assertTrue(chooser.rememberedRandomStarts)
            collecting.cancel()
        }

    @Test
    fun `a pick from a dialog that offers no random starts tick leaves the remembered tick alone`() =
        runTest(UnconfinedTestDispatcher()) {
            prefs.setShuffleRandomStarts(true)
            val shown = mutableListOf<PlacementChooser.Ask>()
            val collecting = launch { chooser.asks.toList(shown) }
            chooser.ask("album play", "An album") {}

            chooser.choose(shown.single(), PlayPlacement.END)

            assertTrue(prefs.settings.value.shuffleRandomStarts)
            collecting.cancel()
        }

    @Test
    fun `cancelling a shuffle dialog leaves the remembered random starts tick alone`() =
        runTest(UnconfinedTestDispatcher()) {
            prefs.setShuffleRandomStarts(true)
            val shown = mutableListOf<PlacementChooser.Ask>()
            val collecting = launch { chooser.asks.toList(shown) }
            chooser.askToShuffle("artist shuffle", "An artist") { _, _ -> }

            chooser.dismissed(shown.single())

            assertTrue(prefs.settings.value.shuffleRandomStarts)
            collecting.cancel()
        }

    @Test
    fun `a plain ask and a shuffle without shorts do not offer the shorts choice`() =
        runTest(UnconfinedTestDispatcher()) {
            val shown = mutableListOf<PlacementChooser.Ask>()
            val collecting = launch { chooser.asks.toList(shown) }

            chooser.ask("album play", "An album") {}
            chooser.askToShuffle("artist shuffle", "An artist") { _, _ -> }

            assertEquals(listOf(false, false), shown.map { it.offersShorts })
            collecting.cancel()
        }

    @Test
    fun `a shuffle with shorts that finds no chooser on screen goes as last chosen with videos only`() {
        prefs.setPlayPlacement(PlayPlacement.AFTER_CURRENT)
        var got: Triple<PlayPlacement, Boolean, Boolean>? = null

        chooser.askToShuffleWithShorts("shuffle all", "A channel") { placement, random, shorts ->
            got = Triple(placement, random, shorts)
        }

        assertEquals(Triple(PlayPlacement.AFTER_CURRENT, false, false), got)
    }

    @Test
    fun `a radio's question offers how varied it is, and the answer is remembered before the radio starts`() =
        runTest(UnconfinedTestDispatcher()) {
            val shown = mutableListOf<PlacementChooser.Ask>()
            val collecting = launch { chooser.asks.toList(shown) }
            var varietyAtTheStart: RadioVariety? = null
            val station = launch {
                chooser.pick("radio start", "A song", offersVariety = true)
                varietyAtTheStart = prefs.settings.value.radioVariety
            }

            assertTrue(shown.single().offersVariety)
            chooser.choose(shown.single(), PlayPlacement.NOW, variety = RadioVariety.ADVENTUROUS)

            station.join()
            assertEquals(RadioVariety.ADVENTUROUS, varietyAtTheStart)
            assertEquals(RadioVariety.ADVENTUROUS, chooser.rememberedVariety)
            collecting.cancel()
        }

    @Test
    fun `a question that does not offer how varied it is never changes it`() =
        runTest(UnconfinedTestDispatcher()) {
            val shown = mutableListOf<PlacementChooser.Ask>()
            val collecting = launch { chooser.asks.toList(shown) }
            chooser.ask("album play", "An album") {}

            chooser.choose(shown.single(), PlayPlacement.NOW, variety = RadioVariety.ADVENTUROUS)

            assertFalse(shown.single().offersVariety)
            assertEquals(RadioVariety.BALANCED, prefs.settings.value.radioVariety)
            collecting.cancel()
        }

    @Test
    fun `a station that asks waits for the pick and gets it back, remembered for next time`() =
        runTest(UnconfinedTestDispatcher()) {
            val shown = mutableListOf<PlacementChooser.Ask>()
            val collecting = launch { chooser.asks.toList(shown) }
            val picked = async { chooser.pick("radio", "A song") }

            assertTrue(picked.isActive)
            chooser.choose(shown.single(), PlayPlacement.END)

            assertEquals(PlayPlacement.END, picked.await())
            assertEquals(PlayPlacement.END, chooser.remembered)
            collecting.cancel()
        }

    @Test
    fun `cancelling the dialog frees a waiting station with no placement`() = runTest(UnconfinedTestDispatcher()) {
        val shown = mutableListOf<PlacementChooser.Ask>()
        val collecting = launch { chooser.asks.toList(shown) }
        val picked = async { chooser.pick("radio", "A song") }

        chooser.dismissed(shown.single())

        assertNull(picked.await())
        collecting.cancel()
    }

    @Test
    fun `a newer ask replacing the dialog frees the station still waiting on the old one`() =
        runTest(UnconfinedTestDispatcher()) {
            val shown = mutableListOf<PlacementChooser.Ask>()
            val collecting = launch { chooser.asks.toList(shown) }
            val first = async { chooser.pick("radio", "A song") }

            chooser.ask("album play", "An album") {}

            assertNull(first.await())
            collecting.cancel()
        }

    @Test
    fun `a station with no chooser on screen gets last chosen straight back`() = runTest {
        prefs.setPlayPlacement(PlayPlacement.END)

        assertEquals(PlayPlacement.END, chooser.pick("radio", "A song"))
    }

    @Test
    fun `a stored name that no longer exists falls back to now`() {
        assertEquals(PlayPlacement.NOW, PlayPlacement.fromStored("SOMETHING_RETIRED"))
        assertEquals(PlayPlacement.NOW, PlayPlacement.fromStored(null))
        PlayPlacement.entries.forEach { assertEquals(it, PlayPlacement.fromStored(it.name)) }
    }
}

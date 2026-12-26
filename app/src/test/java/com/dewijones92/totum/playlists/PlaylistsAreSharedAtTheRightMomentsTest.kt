package com.dewijones92.totum.playlists

import com.dewijones92.totum.data.home.PiKnowledge
import com.dewijones92.totum.data.playlist.SharingTestDevice
import com.dewijones92.totum.data.playlist.SharingTestDevice.Companion.episode
import com.dewijones92.totum.data.playlist.TestPi
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PhoneMediaEntry
import com.dewijones92.totum.domain.PhoneMediaIds
import com.dewijones92.totum.domain.PhoneMediaKind
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.idOnThePi
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.ui.playlist.offersAbout
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistsAreSharedAtTheRightMomentsTest {

    private val pi = TestPi()
    private val device = SharingTestDevice("tablet", pi)
    private val signedIn = MutableStateFlow(true)
    private val shown = MutableStateFlow(false)
    private val online = MutableStateFlow(true)
    private val knowledge = MutableStateFlow<PiKnowledge>(PiKnowledge.Asking)
    private val downloads = MutableStateFlow<Map<MediaItemId, DownloadState>>(emptyMap())

    private val withdrawn = mutableListOf<String>()

    private fun TestScope.shared() = SharedPlaylists(
        device.sharing,
        SharingMoments(device.on, signedIn, shown, online),
        CopiesOfFiles(knowledge, downloads),
        backgroundScope,
        offers = { about, _ -> withdrawn += about },
    )

    private fun testing(test: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher()) { test() }

    @Test
    fun `the Pi is asked when the app comes to the front, the network comes back or somebody signs in`() = testing {
        shared().start()
        assertEquals("nothing is asked behind another app", 0, pi.asks)
        shown.value = true
        val joined = pi.asks
        assertTrue(joined > 0)

        shown.value = false
        assertEquals(joined, pi.asks)
        shown.value = true
        assertEquals(joined + 1, pi.asks)
        online.value = false
        assertEquals(joined + 1, pi.asks)
        online.value = true
        assertEquals(joined + 2, pi.asks)
        signedIn.value = false
        signedIn.value = true
        assertEquals(joined + 3, pi.asks)
    }

    @Test
    fun `with nothing new the Pi is not asked again, however long the app stays open`() = testing {
        shared().start()
        shown.value = true
        val before = pi.asks

        advanceTimeBy(24.hours)

        assertEquals(before, pi.asks)
    }

    @Test
    fun `several changes go together a few seconds after the last one`() = testing {
        shared().start()
        shown.value = true
        val before = pi.asks
        val road = device.store.create("Road")
        repeat(5) {
            advanceTimeBy(1.seconds)
            device.store.addItem(road, episode("$it"))
        }
        assertEquals(before, pi.asks)

        advanceTimeBy(4.seconds)

        assertEquals("one call for the six changes", before + 1, pi.asks)
        assertEquals(6, pi.heard.last().changes.size)
        assertEquals(0, device.waiting())
    }

    @Test
    fun `a change with no answer waits for the next moment and is not tried on a clock`() = testing {
        shared().start()
        shown.value = true
        pi.refusing = TestPi.LOST
        device.store.create("Road")
        advanceTimeBy(24.hours)
        assertTrue(device.waiting() > 0)
        pi.refusing = null
        val before = pi.asks

        online.value = false
        online.value = true

        assertEquals(before + 1, pi.asks)
        assertEquals(0, device.waiting())
    }

    @Test
    fun `switched off, no moment asks the Pi and every playlist stays`() = testing {
        val shared = shared().also { it.start() }
        shown.value = true
        val road = device.store.create("Road")
        device.store.addItem(road, episode("one"))
        advanceTimeBy(4.seconds)
        val before = pi.asks

        device.on.value = false
        shown.value = false
        shown.value = true
        online.value = false
        online.value = true
        device.store.addItem(road, episode("two"))
        advanceTimeBy(4.seconds)
        shared.syncSoon("the page was opened")
        shared.heardOfNumber("another-number-9")

        assertEquals(before, pi.asks)
        assertEquals(mapOf("Road" to listOf("one", "two")), device.shows())
    }

    @Test
    fun `a file of another device can be played here once a copy is on the Pi or here`() = testing {
        val other = SharingTestDevice("phone", pi)
        val file = other.store.create("Files").let { list -> aFile().also { other.store.addItem(list, it) } }
        other.sync()
        val shared = shared().also { it.start() }
        shown.value = true
        val id = file.item.id.idOnThePi

        assertEquals(mapOf(id to "phone"), shared.filesElsewhere.value)
        downloads.value = mapOf(id to DownloadState.Downloaded("/here"))
        assertEquals(emptyMap<MediaItemId, String>(), shared.filesElsewhere.value)
        downloads.value = emptyMap()
        assertEquals(mapOf(id to "phone"), shared.filesElsewhere.value)
    }

    @Test
    fun `a playlist that another device deleted takes back the offers about it, and no other`() = testing {
        val other = SharingTestDevice("phone", pi)
        listOf("Road", "Gym").forEach { other.store.addItem(other.store.create(it), episode("one")) }
        other.sync()
        shared().start()
        shown.value = true
        val road = device.list("Road")
        assertEquals(emptyList<String>(), withdrawn)

        other.store.delete(other.list("Road"))
        other.sync()
        online.value = false
        online.value = true

        assertEquals(setOf("Gym"), device.shows().keys)
        assertEquals(listOf(road.offersAbout), withdrawn)
    }

    private fun aFile(): PlayableItem {
        val path = "/storage/emulated/0/Music/song.m4a"
        val item: MediaItem = PhoneMediaEntry(
            kind = PhoneMediaKind.AUDIO,
            key = PhoneMediaIds.keyOf("f-1", path),
            title = "A song",
            path = path,
            uri = "content://x/1",
        ).toPlayableOrNull()!!.item
        return item.toPlayableOrNull()!!
    }
}

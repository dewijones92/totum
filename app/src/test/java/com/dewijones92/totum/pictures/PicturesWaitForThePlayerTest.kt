package com.dewijones92.totum.pictures

import com.dewijones92.totum.data.pictures.NeededPicture
import com.dewijones92.totum.data.pictures.PictureAnswer
import com.dewijones92.totum.data.pictures.PictureKeeper
import com.dewijones92.totum.data.pictures.PictureNetwork
import com.dewijones92.totum.data.pictures.PictureSource
import com.dewijones92.totum.data.pictures.SavedPictures
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.PlaybackState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class PicturesWaitForThePlayerTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val link = "https://pictures.example/next.jpg"

    private val buffering = PlaybackState(
        itemId = MediaItemId("playing"),
        title = "Playing",
        artist = null,
        artworkUrl = null,
        isPlaying = false,
        positionMs = 0,
        durationMs = null,
        speed = 1f,
        isBuffering = true,
        wantsToPlay = true,
    )

    @Test
    fun `no picture is fetched while the player buffers and it comes once the player plays`() = runTest {
        var player: PlaybackState? = buffering
        val asked = mutableListOf<String>()
        val saved = SavedPictures(folder.root)
        val keeper = PictureKeeper(
            store = saved,
            source = PictureSource { url, _ ->
                asked += url
                PictureAnswer.Got(byteArrayOf(1))
            },
            failuresFile = File(folder.root, "failed-links.tsv"),
            prepared = { it },
            holdOff = { reasonToHoldOff(player, freeBytes = null) },
            now = { testScheduler.currentTime },
        )
        val online = PictureNetwork(online = true, metered = false, mobileAllowed = true)
        backgroundScope.launch { keeper.keepUp(flowOf(listOf(NeededPicture(link, 0, null))), flowOf(online)) }

        advanceTimeBy(MINUTE_MS)
        assertEquals("the player is buffering", emptyList<String>(), asked)

        player = buffering.copy(isBuffering = false, isPlaying = true)
        advanceTimeBy(MINUTE_MS)
        assertEquals(listOf(link), asked)
        assertNotNull(saved.find(link))
    }

    @Test
    fun `a paused player that is still buffering and a phone with room hold nothing up`() {
        assertNull(reasonToHoldOff(buffering.copy(wantsToPlay = false), freeBytes = PLENTY))
        assertNull(reasonToHoldOff(player = null, freeBytes = null))
        assertNotNull("nearly full", reasonToHoldOff(player = null, freeBytes = 1_000))
    }

    private companion object {
        const val MINUTE_MS = 60_000L
        const val PLENTY = 5_000_000_000L
    }
}

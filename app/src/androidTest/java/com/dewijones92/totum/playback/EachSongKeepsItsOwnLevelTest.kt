package com.dewijones92.totum.playback

import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.StatedLoudness
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.support.GappedWav
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

class EachSongKeepsItsOwnLevelTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val activity = ActivityScenarioRule(MainActivity::class.java)

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val container get() = (context.applicationContext as TotumApplication).container
    private val controller get() = container.playbackController
    private val queue get() = container.playbackQueue
    private val gains = CopyOnWriteArrayList<String>()
    private lateinit var sinkBefore: Diag.Sink
    private var gaplessBefore = true

    @Before
    fun setUp() {
        sinkBefore = Diag.sink
        Diag.sink = Diag.Sink { level, tag, message, error ->
            if (tag == "boost" && " gain " in message) gains += message.substringBefore(" (")
            sinkBefore.write(level, tag, message, error)
        }
        runBlocking(Dispatchers.Main) {
            withTimeoutOrNull(TIMEOUT_MS) { while (controller.player == null) delay(POLL_MS) }
            gaplessBefore = container.appPreferences.settings.value.gaplessQueue
            container.appPreferences.setAutoPlayNext(true)
            controller.setSkipSilence(false)
            controller.setVolumeBoost(VolumeBoost.AUTO)
            queue.clear()
            controller.player?.stop()
            controller.player?.clearMediaItems()
        }
    }

    @After
    fun tearDown() {
        Diag.sink = sinkBefore
        runBlocking(Dispatchers.Main) {
            controller.setVolumeBoost(VolumeBoost.OFF)
            container.appPreferences.setGaplessQueue(gaplessBefore)
            queue.clear()
            controller.player?.stop()
            controller.player?.clearMediaItems()
        }
    }

    @Test
    fun withoutAGapBetweenThem() = playsFromTalkOverTwoSongsToTalk(gapless = true)

    @Test
    fun withEachOneBuiltAnew() = playsFromTalkOverTwoSongsToTalk(gapless = false)

    private fun playsFromTalkOverTwoSongsToTalk(gapless: Boolean) = runBlocking(Dispatchers.Main) {
        container.appPreferences.setGaplessQueue(gapless)
        val levels = listOf("first-song" to -22.0, "second-song" to -30.0)
        levels.forEach { (id, lufs) ->
            container.songLoudness.learned(id, listOf(StatedLoudness(lufs, null)), "a test")
        }
        val first = item("talk-before", MediaContentKind.STANDARD, seconds = 30)
        listOf(
            item("first-song", MediaContentKind.MUSIC),
            item("second-song", MediaContentKind.MUSIC, seconds = 30),
            item("talk-after", MediaContentKind.STANDARD, seconds = 30),
        ).forEach { queue.enqueue(it) }
        queue.playNow(first)

        assertEquals("auto", awaitGain("talk-before", null, "auto"))
        queue.playNextInQueue()
        assertEquals("held gain 4.0dB", awaitGain("first-song", -22.0, "held"))
        assertEquals("held gain 12.0dB", awaitGain("second-song", -30.0, "held"))
        queue.playNextInQueue()
        assertEquals("auto", awaitGain("talk-after", null, "auto"))
    }

    private suspend fun awaitGain(id: String, lufs: Double?, wanted: String): String {
        val told = { controller.state.value?.let { it.itemId.value to it.songLufs } }
        withTimeoutOrNull(TIMEOUT_MS) { while (told() != id to lufs) delay(POLL_MS) }
            ?: return "never told that $id has $lufs LUFS, but ${told()}"
        withTimeoutOrNull(TIMEOUT_MS) { while (gains.none { it.startsWith(wanted) }) delay(POLL_MS) }
            ?: return "$id has no $wanted gain, only $gains"
        val said = gains.first { it.startsWith(wanted) }
        gains.clear()
        return if (wanted == "auto") wanted else said
    }

    private fun item(id: String, kind: MediaContentKind, seconds: Int = 5): PlayableItem {
        val file = File(context.cacheDir, "$id.wav")
        file.writeBytes(GappedWav.bytes(bursts = seconds, toneMs = 900, gapMs = 100))
        return PlayableItem(
            item = MediaItem(
                id = MediaItemId(id),
                sourceId = SourceId("test"),
                title = id,
                publishedAt = null,
                duration = null,
                contentKind = kind,
            ),
            handle = PlayHandle.Podcast(file.absolutePath),
        )
    }

    private companion object {
        const val TIMEOUT_MS = 20_000L
        const val POLL_MS = 50L
    }
}

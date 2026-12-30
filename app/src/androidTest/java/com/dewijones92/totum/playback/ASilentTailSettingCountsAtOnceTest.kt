package com.dewijones92.totum.playback

import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.PlaybackWaits
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.seconds

class ASilentTailSettingCountsAtOnceTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val activity = ActivityScenarioRule(MainActivity::class.java)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val setting = MutableStateFlow(true)
    private val said = CopyOnWriteArrayList<String>()

    /** What the player's service was told last, or null when it was told nothing since [said] was cleared. */
    private val tailEnds get() = said.lastOrNull { SAYS in it }?.substringAfter(SAYS)?.toBoolean()

    private suspend fun told(ends: Boolean) =
        withTimeoutOrNull(TIMEOUT) { while (tailEnds != ends) delay(POLL) } != null

    private fun playing(kind: MediaContentKind, then: suspend () -> Unit) = runBlocking(Dispatchers.Main) {
        val clip = File(context.cacheDir, "silent-tail-clip.mp4")
        instrumentation.context.assets.open("clip.mp4").use { input -> clip.outputStream().use(input::copyTo) }
        val work = CoroutineScope(Dispatchers.Main + SupervisorJob())
        val controller = Media3PlaybackController(context, work, silentTailEnds = setting)
        val before = Diag.sink
        Diag.sink = Diag.Sink { level, tag, message, error ->
            said += message
            before.write(level, tag, message, error)
        }
        try {
            withTimeout(TIMEOUT) { while (controller.player == null) delay(POLL) }
            controller.play(item(kind), localPath = clip.absolutePath)
            assertNotNull(PlaybackWaits.awaitStateOf(controller, ID, TIMEOUT) { it.isPlaying })
            then()
        } finally {
            Diag.sink = before
            controller.player?.stop()
            controller.player?.clearMediaItems()
            controller.player?.release()
            work.cancel()
            clip.delete()
        }
    }

    @Test
    fun theSettingCountsForTheItemThatPlays() = playing(MediaContentKind.STANDARD) {
        assertEquals("the item starts with the setting on", true, told(ends = true))
        setting.value = false
        assertEquals("switched off while it plays", true, told(ends = false))
        setting.value = true
        assertEquals("and on again", true, told(ends = true))
    }

    @Test
    fun musicIsNotEndedEarlyByIt() {
        setting.value = false
        playing(MediaContentKind.MUSIC) {
            said.clear()
            setting.value = true
            delay(LONG_ENOUGH)
            assertEquals("music plays to its end whatever the setting", false, tailEnds ?: false)
        }
    }

    private fun item(kind: MediaContentKind) = MediaItem(
        ID,
        SourceId("test:silent-tail"),
        "A made-up talk",
        publishedAt = null,
        duration = 90.seconds,
        contentKind = kind,
    )

    private companion object {
        val ID = MediaItemId("test-silent-tail")
        const val SAYS = "silent tail ends the item: "
        const val TIMEOUT = 15_000L
        const val LONG_ENOUGH = 1_000L
        const val POLL = 50L
    }
}

package com.dewijones92.totum.playback

import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.queue.RefusedTap
import com.dewijones92.totum.queue.SoundOrPicture
import com.dewijones92.totum.queue.SoundWhy
import com.dewijones92.totum.settings.PlaybackMode
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.PlaybackWaits
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File
import kotlin.text.Charsets.ISO_8859_1
import kotlin.time.Duration.Companion.seconds

/**
 * Films whose picture no Android decoder takes, with the app's own player, queue and auto-advance.
 *
 * They are our own test clip, with its picture track relabelled as MPEG-1: a kind of video that the player's MP4 reader
 * knows, and that Android has no decoder for. The items that are only sound are the same clip without its picture.
 */
class APictureNoDecoderTakesGoesOnAsSoundTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val activity = ActivityScenarioRule(MainActivity::class.java)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val container get() = (context.applicationContext as TotumApplication).container
    private val controller get() = container.playbackController
    private val queue get() = container.playbackQueue
    private val clip by lazy { instrumentation.context.assets.open("clip.mp4").use { it.readBytes() } }
    private val files = mutableListOf<File>()
    private val told = mutableListOf<RefusedTap>()
    private val crossed = mutableListOf<String>()
    private lateinit var listening: Job

    @Before
    fun setUp() = runBlocking(Dispatchers.Main) {
        Breadcrumbs.clear()
        withTimeoutOrNull(TIMEOUT_MS) { while (controller.player == null) delay(PlaybackWaits.POLL_MS) }
        assertNotNull("the controller never connected", controller.player)
        container.appPreferences.setAutoPlayNext(true)
        container.appPreferences.setAutoDownloadQueue(false)
        container.appPreferences.setPlaybackMode(PlaybackMode.VIDEO)
        controller.setSkipSilence(false)
        queue.clear()
        listening = CoroutineScope(Dispatchers.Main).launch(start = CoroutineStart.UNDISPATCHED) {
            launch { controller.events.collect { if (it is PlaybackEvent.CrossedOver) crossed += it.itemId.value } }
            queue.refusedTaps.collect { told += it }
        }
    }

    @After
    fun tearDown() = runBlocking(Dispatchers.Main) {
        listening.cancel()
        queue.clear()
        controller.player?.stop()
        controller.player?.clearMediaItems()
        container.appPreferences.setPlaybackMode(PlaybackMode.AUTO)
        container.appPreferences.setAutoDownloadQueue(true)
        files.forEach { it.delete() }
    }

    @Test
    fun itsSoundGoesOnWithAMessageAndThenTheNextItemPlaysWithItsPicture() = runBlocking(Dispatchers.Main) {
        queue.enqueue(film("next", clip))
        queue.playNow(film("no-picture", clip.withAPictureNoDecoderTakes()))

        assertNotNull("nobody was told. ${whatHappened()}", awaitUntil { told.isNotEmpty() })
        assertEquals("no-picture", told.single().title)
        assertEquals("told that its sound goes on", true, told.single().soundPlays)
        assertEquals(
            MediaItemId("no-picture") to SoundOrPicture.Sound(SoundWhy.PICTURE_NOT_SHOWN_HERE),
            queue.soundOrPicture.value,
        )
        assertPlays("no-picture", picture = false)
        // The message comes just before the sound is started again: until then the film itself still runs, and a jump
        // in it is undone by that start.
        assertNotNull(
            "its sound does not play on. ${whatHappened()}",
            awaitUntil { (controller.state.value?.positionMs ?: 0) > UNDER_WAY_MS },
        )

        controller.seekTo(NEAR_THE_END_MS)

        assertPlays("next", picture = true)
        assertEquals("told once. ${whatHappened()}", 1, told.size)
    }

    @Test
    fun oneWithNoSoundEitherIsFollowedByTheNextItem() = runBlocking(Dispatchers.Main) {
        queue.enqueue(film("next", clip))
        queue.playNow(film("nothing-at-all", clip.withAPictureNoDecoderTakes().withoutItsSound()))

        assertPlays("next", picture = true)
        assertEquals("nothing-at-all", told.single().title)
        assertEquals("told that nothing of it plays", false, told.single().soundPlays)
    }

    /**
     * The queue stops the first one and then starts the second, whose tracks the player's controller does not know yet:
     * until the service has answered it still gives those of the first.
     */
    @Test
    fun aSoundNoDecoderTakesIsFollowedByTheNextOneAndThatOneStays() = runBlocking(Dispatchers.Main) {
        queue.playAll(
            listOf(
                soundOnly("no-sound", clip.withASoundNoDecoderTakes()),
                soundOnly("plays", clip),
                soundOnly("plays-later", clip),
            ),
        )

        assertPlays("plays", picture = false)
        delay(IT_STAYS_FOR_MS)

        assertEquals("passed over. ${whatHappened()}", "plays", controller.state.value?.itemId?.value)
        assertEquals("it does not play on. ${whatHappened()}", true, controller.state.value?.isPlaying)
        val said = told.map { it.title to it.soundPlays }
        assertEquals("told once. ${whatHappened()}", listOf("no-sound" to false), said)
    }

    @Test
    fun afterACrossoverItsSoundGoesOnToo() = runBlocking(Dispatchers.Main) {
        val asSound = MediaItemId("no-picture") to SoundOrPicture.Sound(SoundWhy.PICTURE_NOT_SHOWN_HERE)
        crossingTo(film("no-picture", clip.withAPictureNoDecoderTakes()))

        assertNotNull("not as sound. ${whatHappened()}", awaitUntil { queue.soundOrPicture.value == asSound })
        assertPlays("no-picture", picture = false)
        assertEquals("the player crossed by itself. ${whatHappened()}", listOf("no-picture"), crossed)
    }

    @Test
    fun afterACrossoverOneWithNothingLeftIsFollowedByTheNextItem() = runBlocking(Dispatchers.Main) {
        crossingTo(film("nothing-at-all", clip.withAPictureNoDecoderTakes().withoutItsSound()), film("next", clip))

        assertPlays("next", picture = true)
        assertEquals("the player crossed by itself. ${whatHappened()}", "nothing-at-all", crossed.first())
    }

    @Test
    fun oneWithNothingLeftAndNothingAfterItIsStoppedAndPlayTriesItAgain() = runBlocking(Dispatchers.Main) {
        queue.playNow(film("nothing-at-all", clip.withAPictureNoDecoderTakes().withoutItsSound()))
        assertNotNull("it runs on in silence. ${whatHappened()}", awaitUntil { told.size == 1 && isStopped() })
        delay(NOT_TOLD_TWICE_WITHIN_MS)

        controller.togglePlayPause()

        assertNotNull("play was not answered. ${whatHappened()}", awaitUntil { told.size == 2 && isStopped() })
    }

    private fun isStopped() = controller.state.value?.wantsToPlay == false

    /**
     * Whether it is told is not asked after a crossover: one that follows by itself is told once in ten minutes, and
     * another test can have been first.
     *
     * The film before it plays from just before the point at which the next one is put in line.
     */
    private suspend fun crossingTo(vararg items: PlayableItem) {
        container.appPreferences.setGaplessQueue(true)
        queue.playAll(listOf(film("first", clip)) + items)
        assertPlays("first", picture = true)
        controller.seekTo(BEFORE_THE_NEXT_IS_IN_LINE_MS)
    }

    private suspend fun assertPlays(id: String, picture: Boolean) {
        val state = PlaybackWaits.awaitStateOf(controller, MediaItemId(id), TIMEOUT_MS) {
            it.isPlaying && it.hasVideo == picture
        }
        assertNotNull("$id never played with picture=$picture. ${whatHappened()}", state)
    }

    private suspend fun awaitUntil(isSo: () -> Boolean): Unit? = withTimeoutOrNull(TIMEOUT_MS) {
        while (!isSo()) delay(PlaybackWaits.POLL_MS)
    }

    private fun whatHappened() = "state=${controller.state.value} told=$told trail=" +
        Breadcrumbs.snapshot().takeLast(TRAIL).map { it.message }

    private fun ByteArray.withAPictureNoDecoderTakes() = relabelled("avc1", "m1v ").relabelled("avcC", "free")

    /** A track of a kind that the reader does not know is no track to it. */
    private fun ByteArray.withoutItsSound() = relabelled("mp4a", "free")

    /** AC-4, which Android phones have only when their maker paid for it. The box that says it is AAC goes too. */
    private fun ByteArray.withASoundNoDecoderTakes() = relabelled("mp4a", "ac-4").relabelled("esds", "free")

    /** The last one in the file is the one in the track list, which stands after all the frames. */
    private fun ByteArray.relabelled(box: String, asBox: String): ByteArray {
        val at = String(this, ISO_8859_1).lastIndexOf(box)
        check(at > 0) { "no $box in the clip" }
        return copyOf().also { asBox.toByteArray(ISO_8859_1).copyInto(it, at) }
    }

    private fun soundOnly(id: String, bytes: ByteArray) =
        film(id, bytes.relabelled("avc1", "free")) { PlayHandle.Podcast(localPath = it) }

    private fun film(
        id: String,
        bytes: ByteArray,
        handle: (path: String) -> PlayHandle = PlayHandle::LocalVideo,
    ): PlayableItem {
        val file = File(context.cacheDir, "$id.mp4").also { it.writeBytes(bytes) }
        files += file
        return PlayableItem(
            MediaItem(
                id = MediaItemId(id),
                sourceId = SourceId("test:no-decoder"),
                title = id,
                publishedAt = null,
                duration = 90.seconds,
            ),
            handle(file.absolutePath),
        )
    }

    private companion object {
        const val TIMEOUT_MS = 60_000L
        const val UNDER_WAY_MS = 1_500L
        const val NEAR_THE_END_MS = 87_000L
        const val NOT_TOLD_TWICE_WITHIN_MS = 1_500L
        const val IT_STAYS_FOR_MS = 3_000L
        const val BEFORE_THE_NEXT_IS_IN_LINE_MS = 75_000L
        const val TRAIL = 25
    }
}

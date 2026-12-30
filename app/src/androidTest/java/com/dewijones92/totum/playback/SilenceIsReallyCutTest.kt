package com.dewijones92.totum.playback

import android.graphics.ImageFormat
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.Player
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
import com.dewijones92.totum.settings.PlaybackMode
import com.dewijones92.totum.support.DeviceRadios
import com.dewijones92.totum.support.GappedWav
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.PictureWithTheSound
import com.dewijones92.totum.support.PlaybackWaits
import com.dewijones92.totum.support.SilenceTakenOut
import com.dewijones92.totum.support.SoundInterruptions
import com.dewijones92.totum.support.soundANotification
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.Collections

class SilenceIsReallyCutTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val activity = ActivityScenarioRule(MainActivity::class.java)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val app = context.applicationContext as TotumApplication
    private val container get() = app.container
    private val controller get() = container.playbackController
    private val queue get() = container.playbackQueue

    private lateinit var wav: File
    private lateinit var video: File
    private lateinit var mp3: File
    private lateinit var aac: File
    private lateinit var quiet: File
    private var autoPlayNextBefore = true
    private var playbackModeBefore = PlaybackMode.AUTO
    private var heldBackMs = 0L

    @Before
    fun setUp() {
        wav = File(context.cacheDir, "gapped.wav").apply {
            writeBytes(GappedWav.bytes(bursts = BURSTS, toneMs = TONE_MS, gapMs = GAP_MS))
        }
        video = asset("gaps.mp4")
        mp3 = asset("gaps.mp3")
        aac = asset("gaps.m4a")
        quiet = asset("gaps-quiet.mp3")
        runBlocking(Dispatchers.Main) {
            withTimeoutOrNull(TIMEOUT_MS) { while (controller.player == null) delay(PlaybackWaits.POLL_MS) }
            assertNotNull("the media controller never connected", controller.player)
            autoPlayNextBefore = container.appPreferences.settings.value.autoPlayNext
            container.appPreferences.setAutoPlayNext(false)
            playbackModeBefore = container.appPreferences.settings.value.playbackMode
            container.appPreferences.setPlaybackMode(PlaybackMode.VIDEO)
            controller.setSpeed(1f)
            queue.clear()
            controller.player?.stop()
            controller.player?.clearMediaItems()
        }
    }

    @After
    fun tearDown() = runBlocking(Dispatchers.Main) {
        controller.setSkipSilence(false)
        controller.setVolumeBoost(VolumeBoost.OFF)
        controller.setSpeed(1f)
        container.appPreferences.setAutoPlayNext(autoPlayNextBefore)
        container.appPreferences.setPlaybackMode(playbackModeBefore)
        queue.clear()
        controller.player?.stop()
        controller.player?.clearMediaItems()
        listOf(wav, video, mp3, aac, quiet).forEach(File::delete)
        DeviceRadios.goOnline()
        Unit
    }

    @Test
    fun `a podcast with skip-silence on plays its sound and little else`() = runBlocking(Dispatchers.Main) {
        controller.setSkipSilence(true)
        val tookMs = playToTheEnd("gapped-wav", wav)
        assertCut("podcast", tookMs)
    }

    @Test
    fun `an mp3 podcast with skip-silence on plays its sound and little else`() = runBlocking(Dispatchers.Main) {
        controller.setSkipSilence(true)
        val tookMs = playToTheEnd("gapped-mp3", mp3)
        assertCut("mp3 podcast", tookMs)
    }

    @Test
    fun `a stereo aac podcast with skip-silence on plays its sound and little else`() = runBlocking(Dispatchers.Main) {
        controller.setSkipSilence(true)
        val tookMs = playToTheEnd("gapped-aac", aac)
        assertCut("aac podcast", tookMs)
    }

    @Test
    fun `a quiet podcast with the boost on comes up loud and still has its pauses cut`() = runBlocking(
        Dispatchers.Main
    ) {
        controller.setVolumeBoost(VolumeBoost.AUTO)
        controller.setSkipSilence(true)
        val id = "gapped-quiet"
        playFromTheStart(item(id, quiet))
        awaitMoving(id)
        val tookMs = timeToEnd(id)
        val boostLines = Breadcrumbs.snapshot().map { it.message }.filter { "auto gain" in it }
        val gainDb = boostLines.mapNotNull { GAIN.find(it)?.groupValues?.get(1)?.toFloatOrNull() }.maxOrNull()

        assertCut("quiet podcast, boosted", tookMs)
        assertTrue("the boost never said what it was doing: $boostLines", gainDb != null)
        assertTrue(
            "a recording this quiet should get nearly all of the +30dB, got $gainDb",
            gainDb!! >= MIN_QUIET_GAIN_DB
        )
        assertTrue("the boost clipped: $boostLines", boostLines.all { "clipped=0" in it })
    }

    @Test
    fun `a notification that sounds meanwhile is not taken for silence left in`() = runBlocking(Dispatchers.Main) {
        controller.setSkipSilence(true)
        val id = "gapped-wav-interrupted"
        // More talk than pauses: with mostly pauses a slow machine never fills the output and hears the sound too late.
        wav.writeBytes(GappedWav.bytes(bursts = TALK_BURSTS, toneMs = TALK_MS, gapMs = GAP_MS))
        playFromTheStart(item(id, wav))
        awaitMoving(id)
        val notification = launch { soundANotification(context, NOTIFICATION_MS) { awaitHeldBack() } }
        val tookMs = timeToEnd(id)
        notification.join()

        assertTrue("the sound never held the podcast back (${heldBackMs}ms)", heldBackMs >= NOTIFICATION_MS / 2)
        assertCut("interrupted podcast", tookMs, pauses = TALK_BURSTS, toneMs = TALK_MS)
    }

    @Test
    fun `the gaps stay cut after a seek`() = runBlocking(Dispatchers.Main) {
        controller.setSkipSilence(true)
        val id = "gapped-wav-seek"
        playFromTheStart(item(id, wav))
        awaitMoving(id)
        controller.player?.seekTo(SEEK_TO_MS)
        val tookMs = timeToEnd(id)
        assertCut("after a seek", tookMs, pauses = GAPS - 1)
    }

    @Test
    fun `the gaps stay cut after the speed changes`() = runBlocking(Dispatchers.Main) {
        controller.setSkipSilence(true)
        val id = "gapped-wav-speed"
        playFromTheStart(item(id, wav))
        awaitMoving(id)
        controller.setSpeed(FAST)
        val tookMs = timeToEnd(id)
        assertCut("after a speed change", tookMs, speed = FAST)
    }

    @Test
    fun `a video with skip-silence on plays its sound and little else`() = runBlocking(Dispatchers.Main) {
        controller.setSkipSilence(true)
        val tookMs = playToTheEnd("gapped-video", video)
        assertCut("video", tookMs)
    }

    @Test
    fun `a video shows the frames of its sound and skips the frames of its pauses`() = runBlocking(Dispatchers.Main) {
        val id = "gapped-video-picture"
        val shown = Collections.synchronizedList(mutableListOf<Int>())
        val timeline = Collections.synchronizedList(mutableListOf<Long>())
        val thread = HandlerThread("frames").apply { start() }
        val reader = ImageReader.newInstance(FRAME_EDGE, FRAME_EDGE, ImageFormat.YUV_420_888, READER_IMAGES)
        reader.setOnImageAvailableListener(
            {
                it.acquireLatestImage()?.use { image ->
                    shown += frameIndexOf(image)
                    timeline += SystemClock.elapsedRealtime()
                }
            },
            Handler(thread.looper),
        )
        try {
            controller.player?.setVideoSurface(reader.surface)
            controller.setSkipSilence(true)
            val tookMs = playToTheEnd(id, video)
            val frames = shown.toList()
            val times = timeline.toList()
            frames.indices.chunked(LOG_CHUNK).forEach { chunk ->
                Log.i(
                    TAG,
                    "dewidebug silence-cut frames " +
                        chunk.joinToString(" ") { "${times[it] - times[0]}:${frames[it]}" }
                )
            }
            val inSound = frames.count { (it % FRAMES_PER_BURST) < FRAMES_PER_TONE }
            val picture = PictureWithTheSound(frames, said(), FRAMES_PER_BURST, FRAMES_PER_TONE)
            Log.i(
                TAG,
                "dewidebug silence-cut picture shown=${frames.size} inSound=$inSound " +
                    "inEachPause=${picture.inEachPause} leftOut=${picture.leftOut} last=${frames.lastOrNull()}"
            )
            assertTrue(
                "no frame was ever drawn, so nothing here says anything about the picture",
                frames.size >= MIN_FRAMES_SHOWN
            )
            assertNull("the picture did not stay with the sound (${picture.inEachPause})", picture.fault)
            assertTrue(
                "the picture never reached the end with the sound (last frame ${frames.lastOrNull()})",
                (frames.lastOrNull() ?: 0) >= LAST_BURST_FIRST_FRAME,
            )
            assertCut("video with a picture", tookMs)
        } finally {
            controller.player?.clearVideoSurface()
            reader.close()
            thread.quitSafely()
        }
    }

    private fun frameIndexOf(image: Image): Int {
        val plane = image.planes[0]
        fun luma(
            y: Int
        ): Int = plane.buffer.get(y * plane.rowStride + image.width / 2 * plane.pixelStride).toInt() and 0xFF
        val coarse = Math.round((luma(image.height / 4) - LUMA_FLOOR) / LUMA_STEP.toFloat())
        val fine = Math.round((luma(image.height * 3 / 4) - LUMA_FLOOR) / LUMA_STEP.toFloat())
        return coarse * FINE_STEPS + fine
    }

    private suspend fun playFromTheStart(item: PlayableItem) {
        Breadcrumbs.clear()
        queue.playNow(item)
    }

    private suspend fun playToTheEnd(id: String, file: File): Long {
        playFromTheStart(item(id, file))
        awaitMoving(id)
        return timeToEnd(id)
    }

    private suspend fun awaitMoving(id: String) {
        val moving = PlaybackWaits.awaitStateOf(controller, MediaItemId(id), TIMEOUT_MS) {
            it.isPlaying && it.positionMs > 0
        }
        assertNotNull("$id never started; playing ${PlaybackWaits.whatIsActuallyPlaying(controller)}", moving)
    }

    private suspend fun awaitHeldBack() {
        withTimeoutOrNull(TIMEOUT_MS) {
            while (controller.player?.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
                delay(PlaybackWaits.POLL_MS)
            }
        }
    }

    private fun asset(name: String): File = File(context.cacheDir, name).also { file ->
        instrumentation.context.assets.open(name).use { input -> file.outputStream().use(input::copyTo) }
    }

    /** From now until [id] ends, without the time a notification's sound held it back. */
    private suspend fun timeToEnd(id: String): Long {
        val interruptions = SoundInterruptions(checkNotNull(controller.player))
        val start = SystemClock.elapsedRealtime()
        var nextLog = start
        val ended = PlaybackWaits.awaitStateOf(controller, MediaItemId(id), TIMEOUT_MS) {
            val now = SystemClock.elapsedRealtime()
            if (now >= nextLog) {
                nextLog = now + PROGRESS_LOG_MS
                Log.i(
                    TAG,
                    "dewidebug silence-cut $id at ${now - start}ms position=${it.positionMs} " +
                        "playing=${it.isPlaying} buffering=${it.isBuffering}"
                )
            }
            it.hasEnded
        }
        val wall = SystemClock.elapsedRealtime() - start
        heldBackMs = interruptions.totalMs
        interruptions.close()
        // No fault by themselves: a machine that decodes too slowly runs dry however much sound the player asks for.
        Log.i(
            TAG,
            "dewidebug silence-cut $id ended=${ended != null} wall=${wall}ms media=${MEDIA_MS}ms " +
                "heldBackByOtherSounds=${heldBackMs}ms underruns=${dropouts()}"
        )
        assertNotNull("$id never reached its end in ${TIMEOUT_MS}ms", ended)
        return wall - heldBackMs
    }

    private fun dropouts(): List<String> = said().filter { "audio underrun" in it }

    private fun said(): List<String> = Breadcrumbs.snapshot().map { it.message }

    /**
     * The player's own count of what it took out decides, and no count is a failure. The clock only says that it was
     * not heard either: no machine plays the sound with its pauses in less time than it lasts. It is left out in one
     * case only: when the player itself says that its output ran dry in this run, for then the sound alone can take
     * longer than that. A run that was merely slow is still held to it. [pauses] are the ones still to come at the
     * start.
     *
     * The player is stopped first: it writes the count when its sound is thrown away, and not by itself at the end.
     */
    private suspend fun assertCut(
        what: String,
        tookMs: Long,
        pauses: Int = GAPS,
        toneMs: Int = TONE_MS,
        speed: Float = 1f,
    ) {
        controller.player?.stop()
        val audioMs = pauses * (toneMs + GAP_MS).toLong()
        val enoughMs = pauses * GAP_MS - GAP_MS / 2L
        fun takenOut() = SilenceTakenOut(said(), audioMs)
        withTimeoutOrNull(COUNT_MS) { while (takenOut().totalMs < enoughMs) delay(PlaybackWaits.POLL_MS) }
        val out = takenOut()
        assertTrue(
            "$what, by the player's own count: a pause was played and not cut: ${out.totalMs}ms of silence was " +
                "taken out of ${pauses * GAP_MS}ms, and with every pause cut it is over ${enoughMs}ms: " +
                "${out.stretches}",
            out.totalMs >= enoughMs,
        )
        val uncutMs = (audioMs / speed).toLong()
        val dry = dropouts().size
        val decidedBy = if (dry == 0) "the count and the clock" else "the count alone, the output ran dry $dry time(s)"
        Log.i(TAG, "dewidebug silence-cut $what: decided by $decidedBy")
        assertTrue(
            "$what, by the clock: took ${tookMs}ms, and with every pause heard it is ${uncutMs}ms. " +
                "The player never said that its output ran dry",
            tookMs < uncutMs || dry > 0,
        )
        val buffers = said().mapNotNull { OUTPUT_BUFFER.find(it)?.groupValues?.get(1)?.toLong() }
        assertTrue(
            "$what: the output holds $buffers ms; under ${ROOMY_BUFFER_MS}ms the sound breaks up at every cut",
            buffers.isNotEmpty() && buffers.all { it >= ROOMY_BUFFER_MS },
        )
    }

    private fun item(id: String, file: File) = PlayableItem(
        item = MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("test"),
            title = id,
            publishedAt = null,
            duration = null,
            mediaUrl = null,
        ),
        handle = PlayHandle.Podcast(file.absolutePath),
    )

    private companion object {
        const val TAG = "SilenceIsReallyCut"
        const val BURSTS = 8
        const val GAPS = BURSTS
        const val TONE_MS = 1_000
        const val GAP_MS = 2_000
        const val MEDIA_MS = BURSTS * (TONE_MS + GAP_MS)
        const val SEEK_TO_MS = 3_000L
        const val FAST = 2f
        const val COUNT_MS = 5_000L
        const val ROOMY_BUFFER_MS = 1_000L
        val OUTPUT_BUFFER = Regex("audio output buffer (\\d+)ms \\(skip-silence=true\\)")
        const val TIMEOUT_MS = 60_000L

        // As long as the sound that held these tests back in CI, and under the 3 s after which talk is rewound.
        const val NOTIFICATION_MS = 2_300L

        // 18 s of talk and 12 s of pauses, so that also a slow machine is done before the clock is up.
        const val TALK_BURSTS = 6
        const val TALK_MS = 3_000
        const val FRAME_EDGE = 64
        const val READER_IMAGES = 4
        const val FRAMES_PER_BURST = 45
        const val FRAMES_PER_TONE = 15
        const val LAST_BURST_FIRST_FRAME = (BURSTS - 1) * FRAMES_PER_BURST
        const val MIN_FRAMES_SHOWN = 60
        const val LUMA_FLOOR = 16
        const val LUMA_STEP = 10
        const val FINE_STEPS = 20
        const val LOG_CHUNK = 40
        const val PROGRESS_LOG_MS = 500L
        const val MIN_QUIET_GAIN_DB = 25f
        val GAIN = Regex("auto gain (-?[0-9.]+)dB")
    }
}

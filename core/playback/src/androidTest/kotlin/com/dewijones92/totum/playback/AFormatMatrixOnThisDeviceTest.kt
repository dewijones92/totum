package com.dewijones92.totum.playback

import android.graphics.ImageFormat
import android.media.ImageReader
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.Surface
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.extractors.totumExtractors
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@UnstableApi
@RunWith(AndroidJUnit4::class)
class AFormatMatrixOnThisDeviceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val arguments = InstrumentationRegistry.getArguments()
    private val context get() = instrumentation.targetContext
    private val main = Handler(Looper.getMainLooper())

    private fun <T> onMain(block: () -> T): T {
        val result = AtomicReference<T>()
        val failure = AtomicReference<Throwable?>()
        val done = CountDownLatch(1)
        main.post {
            try {
                result.set(block())
            } catch (e: IllegalStateException) {
                failure.set(e)
            }
            done.countDown()
        }
        check(done.await(MAIN_WAIT_S, TimeUnit.SECONDS)) { "the main thread did not answer in ${MAIN_WAIT_S}s" }
        failure.get()?.let { throw it }
        return result.get()
    }

    @Test
    fun everyFileOfTheCorpusIsPlayedAndWhatHappenedIsWritten() {
        val dir = File(arguments.getString("corpus") ?: File(context.getExternalFilesDir(null), "format-corpus").path)
        assumeTrue("no corpus at $dir: nothing to measure", File(dir, "manifest.json").exists())
        val files = JSONObject(File(dir, "manifest.json").readText()).getJSONArray("files")
        val run = arguments.getString("run") ?: "default"
        val out = File(File(context.getExternalFilesDir(null), "format-matrix"), run).apply { mkdirs() }
        val done = File(out, "results").apply { mkdirs() }
        val marker = File(out, "playing.txt")
        recordACrash(marker, done, files)
        playEach(dir, files, done, marker)
        val ids = (0 until files.length()).map { files.getJSONObject(it).getString("id") }
        val finished = ids.map { File(done, "$it.json") }.filter { it.exists() }
        val rows = finished.map { JSONObject(it.readText()) }
        val device = FormatMatrixReport.deviceJson()
        val json = JSONObject().put("device", device).put("seconds", PLAY_TO_MS / MS).put("results", JSONArray(rows))
        File(out, "phone-matrix.json").writeText(json.toString(1))
        File(out, "phone-matrix.md").writeText(FormatMatrixReport.markdown(device, rows))
        Log.i(TAG, "dewidebug format-matrix wrote ${rows.size} result(s) to $out")
    }

    private fun recordACrash(marker: File, done: File, files: JSONArray) {
        val crashed = marker.takeIf { it.exists() }?.readText()?.trim().orEmpty()
        if (crashed.isEmpty() || File(done, "$crashed.json").exists()) return
        val entry = (0 until files.length()).map { files.getJSONObject(it) }.first { it.getString("id") == crashed }
        Log.w(TAG, "dewidebug format-matrix $crashed was playing when the process died; recorded as a crash")
        val crash = FormatMatrixReport.crashJson(crashed, entry.getString("file"), entry.getJSONObject("expect"))
        File(done, "$crashed.json").writeText(crash.toString(1))
    }

    private fun playEach(dir: File, files: JSONArray, done: File, marker: File) {
        val only = arguments.getString("only")?.split(",")?.filter { it.isNotBlank() }.orEmpty()
        var number = 0
        for (i in 0 until files.length()) {
            val entry = files.getJSONObject(i)
            val id = entry.getString("id")
            val file = File(dir, entry.getString("file"))
            val wanted = only.isEmpty() || only.any { id.contains(it) }
            if (!wanted || !file.exists() || File(done, "$id.json").exists()) continue
            Log.i(TAG, "dewidebug format-matrix [${++number}] $id")
            marker.writeText(id)
            val result = play(id, file, entry.getJSONObject("expect"))
            File(done, "$id.json").writeText(FormatMatrixReport.fileJson(result).toString(1))
            marker.writeText("")
        }
    }

    private class Throwaway(id: String, expected: JSONObject) {
        private val thread = HandlerThread("format-matrix-frames").apply { start() }
        private val refused = AtomicInteger()
        private val video = expected.optJSONObject("video")
        val reader: ImageReader = ImageReader.newInstance(
            video?.optInt("width", DEFAULT_SIDE) ?: DEFAULT_SIDE,
            video?.optInt("height", DEFAULT_SIDE) ?: DEFAULT_SIDE,
            ImageFormat.YUV_420_888,
            READER_IMAGES,
        )

        init {
            reader.setOnImageAvailableListener(
                {
                    try {
                        it.acquireLatestImage()?.close()
                    } catch (e: UnsupportedOperationException) {
                        if (refused.getAndIncrement() == 0) {
                            Log.i(TAG, "dewidebug format-matrix $id: the throwaway surface cannot hold the output: $e")
                        }
                    }
                },
                Handler(thread.looper),
            )
        }

        fun close() {
            reader.close()
            thread.quitSafely()
        }
    }

    private fun play(id: String, file: File, expected: JSONObject): FileResult {
        val observation = FormatMatrixObservation()
        val throwaway = Throwaway(id, expected)
        val player = onMain { buildPlayer(observation, throwaway.reader.surface) }
        try {
            onMain {
                player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                player.prepare()
                player.play()
            }
            val reached = awaitPlaying(player, observation)
            val seek = checkSeek(player, observation, reached)
            val video = onMain { rendered(player.videoDecoderCounters) }
            val audio = onMain { rendered(player.audioDecoderCounters) }
            return FileResult(
                id, file.name, expected, observation, reached.last.position, reached.last.duration,
                reached.last.seekable, seek?.first ?: -1L, seek?.second ?: -1L, video, audio, reached.reached,
                reached.timedOut,
            )
        } finally {
            onMain { player.release() }
            throwaway.close()
        }
    }

    private fun rendered(counters: androidx.media3.exoplayer.DecoderCounters?): Int {
        counters?.ensureUpdated()
        return counters?.renderedOutputBufferCount ?: 0
    }

    private class Snapshot(val state: Int, val position: Long, val duration: Long, val seekable: Boolean)

    private class Reached(val last: Snapshot, val reached: Boolean, val timedOut: Boolean)

    private fun snapshot(player: ExoPlayer): Snapshot = onMain {
        Snapshot(player.playbackState, player.currentPosition, player.duration, player.isCurrentMediaItemSeekable)
    }

    private fun awaitPlaying(player: ExoPlayer, observation: FormatMatrixObservation): Reached {
        val deadline = System.currentTimeMillis() + START_TIMEOUT_MS
        while (true) {
            val now = snapshot(player)
            when {
                observation.errorCode != null -> return Reached(now, reached = false, timedOut = false)
                now.position >= PLAY_TO_MS && now.state == Player.STATE_READY -> return Reached(now, true, false)
                now.state == Player.STATE_ENDED -> return Reached(now, reached = false, timedOut = false)
                System.currentTimeMillis() > deadline -> return Reached(now, reached = false, timedOut = true)
            }
            Thread.sleep(POLL_MS)
        }
    }

    private fun checkSeek(player: ExoPlayer, observation: FormatMatrixObservation, after: Reached): Pair<Long, Long>? {
        val last = after.last
        if (!after.reached || !last.seekable || last.duration <= SEEK_MIN_DURATION_MS) return null
        val target = minOf(last.duration - SEEK_FROM_END_MS, SEEK_TO_MS)
        onMain { player.seekTo(target) }
        val until = System.currentTimeMillis() + SEEK_TIMEOUT_MS
        while (System.currentTimeMillis() < until && observation.errorCode == null) {
            val now = snapshot(player)
            if (now.state == Player.STATE_READY && now.position >= target) return target to now.position
            Thread.sleep(POLL_MS)
        }
        return target to -1L
    }

    private fun sources(): DefaultMediaSourceFactory = when (arguments.getString("plain")) {
        "true" -> {
            Log.i(TAG, "dewidebug format-matrix: PLAIN control, Media3's own extractors, none of Totum's wrappers")
            DefaultMediaSourceFactory(context)
        }
        "extractors" -> {
            Log.i(TAG, "dewidebug format-matrix: CONTROL, Totum's extractor wrappers on Media3's own data source")
            DefaultMediaSourceFactory(context, totumExtractors())
        }
        else -> playbackSources(context)
    }

    private fun buildPlayer(observation: FormatMatrixObservation, surface: Surface): ExoPlayer {
        val presence = SilenceVideoPresence()
        val renderers = silenceAwareRenderers(
            context,
            SilenceCuttingAudioProcessor(),
            BoostingAudioProcessor(),
            presence,
        ) { false }
        return silenceAwarePlayer(context)
            .setRenderersFactory(renderers)
            .setMediaSourceFactory(sources())
            .build().apply {
                addAnalyticsListener(presence)
                addAnalyticsListener(observation)
                addListener(observation)
                volume = 0f
                setVideoSurface(surface)
                trackSelectionParameters = TrackSelectionParameters.Builder(context)
                    .setPreferredTextLanguage("eng")
                    .setSelectUndeterminedTextLanguage(true)
                    .build()
            }
    }

    private companion object {
        const val TAG = "dewidebug"
        const val MAIN_WAIT_S = 10L
        const val START_TIMEOUT_MS = 25_000L
        const val PLAY_TO_MS = 4_500L
        const val MS = 1000
        const val POLL_MS = 250L
        const val SEEK_TO_MS = 12_000L
        const val SEEK_FROM_END_MS = 3_000L
        const val SEEK_MIN_DURATION_MS = 8_000L
        const val SEEK_TIMEOUT_MS = 8_000L
        const val DEFAULT_SIDE = 640
        const val READER_IMAGES = 4
    }
}

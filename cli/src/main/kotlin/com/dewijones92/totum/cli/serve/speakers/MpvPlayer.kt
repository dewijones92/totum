package com.dewijones92.totum.cli.serve.speakers

import com.dewijones92.totum.cli.serve.relay.SoundCut
import com.dewijones92.totum.cli.serve.relay.withoutRelayTokens
import com.dewijones92.totum.cli.serve.sound.Pipeline
import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.cli.serve.sound.SOUND_CHANNELS
import com.dewijones92.totum.cli.serve.sound.SOUND_RATE
import com.dewijones92.totum.cli.serve.sound.SoundJob
import com.dewijones92.totum.cli.serve.targets.PlayRequest
import com.dewijones92.totum.cli.serve.targets.TargetPlayer
import com.dewijones92.totum.cli.serve.targets.withoutApiKeys
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.LocalManifests
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.abs

@Suppress("LongParameterList", "TooManyFunctions")
internal class MpvPlayer(
    private val id: String,
    private val dir: File,
    private val mpv: String = System.getenv("TOTUM_MPV") ?: "mpv",
    private val processed: ProcessedSound = ProcessedSound(),
    private val locally: (label: String, url: String) -> String = { _, url -> url },
    private val lengthMsOf: (url: String) -> Long? = { url -> processed.durationUs(url)?.let { it / US_PER_MS } },
    private val link: LinkProbe? = null,
    private val nowSeconds: () -> Long = { System.currentTimeMillis() / US_PER_MS },
    private val exitObserved: () -> Unit = {},
    private val doneWith: (address: String) -> SoundCut? = { null },
) : TargetPlayer {
    private val socket = File(dir, "mpv-$id.sock")
    private val ipc = MpvIpc(id, socket) { process != null }
    private val underruns = UnderrunCounter(File(dir, "mpv-$id.log"))

    private val lifecycle = Any()

    @Volatile
    private var process: Process? = null

    private var playedFrom: String? = null

    override var onEnded: (failed: Boolean) -> Unit = {}

    @Volatile
    private var pipeline: Pipeline? = null

    @Volatile
    private var pipelineFailed = false

    @Volatile
    private var offsetMs = 0L

    @Volatile
    private var chosenVolume: Int? = null

    @Volatile
    private var sourceLengthMs: Long? = null

    @Volatile
    override var failure: String? = null
        private set

    @Volatile
    override var audioOutputFailed: Boolean = false
        private set

    @Volatile
    override var soundCutShort: Boolean = false
        private set

    @Volatile
    private var lastRequest: PlayRequest? = null

    @Volatile
    private var paused = false

    override fun play(request: PlayRequest) = launch(request, startPaused = false)

    private fun launch(request: PlayRequest, startPaused: Boolean) =
        synchronized(lifecycle) { launchLocked(request, startPaused) }

    private fun launchLocked(request: PlayRequest, startPaused: Boolean) {
        stop()
        dir.mkdirs()
        socket.delete()
        val log = File(dir, "mpv-$id.log")
        val piped = request.sound.changesSound
        val address = locally(id, request.url)
        val live = LocalManifests.isLive(request.url) || LocalManifests.isLive(address)
        val startAt = if (live) emptyList() else listOf("--start=${request.startAtMs / MS_PER_S.toDouble()}")
        val source = if (piped) PIPED_SOURCE else startAt + listOf("--", address)
        val command = listOf(
            mpv, "--no-video", "--no-input-terminal", "--msg-level=all=warn", "--term-status-msg=", "--idle=no",
            "--audio-device=pulse/${request.destination}", "--input-ipc-server=${socket.path}",
        ) + listOfNotNull("--pause".takeIf { startPaused }, chosenVolume?.let { "--volume=$it" }) + source
        val started = ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log).start()
        process = started
        playedFrom = address
        lastRequest = request
        paused = startPaused
        pipelineFailed = false
        failure = null
        audioOutputFailed = false
        soundCutShort = false
        offsetMs = if (piped) request.startAtMs else 0L
        sourceLengthMs = null
        underruns.reset()
        learnLength(started, address, piped, live)
        pipeline = if (piped) {
            processed.toSink(
                SoundJob(id, address, request.sound, request.startAtMs),
                started.outputStream,
            ) { failed ->
                if (failed) pipelineFailed = true
            }
        } else {
            runCatching { started.outputStream.close() }
            null
        }
        Diag.log(
            "speakers",
            "$id: mpv ${started.pid()} on ${request.destination} volume=${chosenVolume ?: "untouched"} " +
                "${sourceKind(request.url, address)}${if (live) " live" else ""} sound=${request.sound} " +
                "from=${if (live) "the live edge" else "${request.startAtMs}ms"}" +
                if (startPaused) " paused" else "",
        )
        thread(name = "mpv-$id", isDaemon = true) {
            val code = started.waitFor()
            synchronized(lifecycle) {
                if (process === started) {
                    exitObserved()
                    ended(started, log, code, address)
                }
            }
        }
    }

    private fun ended(started: Process, log: File, code: Int, address: String) {
        process = null
        noteTheLength()
        pipeline?.stop()
        pipeline = null
        val tail = runCatching { log.readLines().takeLast(LOG_LINES).joinToString(" | ") }.getOrDefault("")
            .withoutApiKeys().withoutRelayTokens()
        val cut = doneWith(address)
        val failed = code != 0 || pipelineFailed || cut != null
        failure = if (failed) cut?.why ?: failureOf(code, pipelineFailed, tail) else null
        audioOutputFailed = failed && AUDIO_OUTPUT_FAILED in tail
        soundCutShort = cut?.heard == true
        Diag.log(
            "speakers",
            "$id: mpv ${started.pid()} ended, exit $code pipelineFailed=$pipelineFailed cutShort=${cut != null} " +
                "heard=${cut?.heard} " +
                "audioOutputFailed=$audioOutputFailed" +
                if (failed) ": $tail" else ""
        )
        onEnded(failed)
    }

    private fun learnLength(started: Process, address: String, piped: Boolean, live: Boolean) {
        if (!piped || live) return
        thread(name = "mpv-length-$id", isDaemon = true) {
            val ms = lengthMsOf(address)
            if (process !== started) return@thread
            sourceLengthMs = ms
            val said = ms?.let { "${it}ms long" } ?: "of a length ffprobe could not tell"
            Diag.log("speakers", "$id: the source is $said (asked of ffprobe: mpv sees only the processed sound)")
        }
    }

    private fun noteTheLength() {
        val read = pipeline?.readMs ?: return
        val length = sourceLengthMs
        Diag.log(
            "speakers",
            "dewidebug $id: the sound was read to ${offsetMs + read}ms, and its length is " +
                "${length?.let { "${it}ms" } ?: "not known"}; for the log only, as a length can be wrong",
        )
    }

    private fun failureOf(code: Int, pipelineFailed: Boolean, tail: String): String =
        "the player exited with code $code" + (if (pipelineFailed) " and the sound pipeline failed" else "") +
            (if (tail.isNotBlank()) ": ${tail.takeLast(FAILURE_CHARS)}" else "")

    private fun sourceKind(url: String, address: String): String = when {
        url.startsWith("/") -> "file"
        address != url -> "relayed stream"
        else -> "stream"
    }

    override fun pause(paused: Boolean) {
        this.paused = paused
        ipc.set("pause", JsonPrimitive(paused))
    }

    override fun seek(positionMs: Long) {
        val request = lastRequest
        if (process == null || request == null) {
            Diag.log("speakers", "dewidebug $id: seek to ${positionMs}ms ignored, nothing is playing")
            return
        }
        val piped = pipeline != null
        val refusal = if (piped) PIPE_CANNOT_SEEK else refusalOfSeek(positionMs)
        if (refusal == null) {
            Diag.log("speakers", "dewidebug $id: mpv took the seek to ${positionMs}ms [piped=false paused=$paused]")
            return
        }
        Diag.log(
            "speakers",
            "dewidebug $id: seek to ${positionMs}ms is not something mpv can do in place ($refusal), so " +
                "the item is started again from there [piped=$piped paused=$paused was at ${this.positionMs}ms]",
        )
        launch(request.copy(startAtMs = positionMs), startPaused = paused)
    }

    private fun refusalOfSeek(positionMs: Long): String? {
        val seekable = ipc.property("seekable")?.jsonPrimitive?.booleanOrNull
        if (seekable == false) return "mpv says this stream is not seekable"
        val reply = ipc.exchange(
            JsonPrimitive("seek"),
            JsonPrimitive(positionMs / MS_PER_S.toDouble()),
            JsonPrimitive("absolute"),
        )
        return when {
            reply == null -> unansweredSeek(positionMs)
            !reply.succeeded -> "mpv answered \"${reply.error}\" to the seek"
            else -> null
        }
    }

    private fun unansweredSeek(target: Long): String? {
        repeat(SEEK_RECHECKS) { attempt ->
            val place = seconds("time-pos")
            val near = place != null && abs(place - target) <= SEEK_NEAR_MS
            Diag.log(
                "speakers",
                "dewidebug $id: mpv gave no answer to the seek to ${target}ms in time, which is not a refusal; " +
                    "re-read its place [try=${attempt + 1}/$SEEK_RECHECKS place=${place ?: "no answer"}ms " +
                    "near=$near paused=$paused]",
            )
            if (near) return null
            Thread.sleep(SEEK_RECHECK_GAP_MS)
        }
        return "mpv did not answer the seek and its place never came near ${target}ms"
    }

    override fun linkReport(): String? {
        if (process == null) return null
        val fresh = underruns.newSinceLast()
        return LinkWords.line(link?.sample(), nowSeconds(), fresh, underruns.total)
    }

    override val volumePercent: Int? get() = chosenVolume

    override val fadeBasePercent: Int? get() = chosenVolume ?: MPV_OWN_VOLUME

    override fun volume(percent: Int) {
        chosenVolume = percent
        ipc.set("volume", JsonPrimitive(percent))
    }

    override fun stop() = synchronized(lifecycle) { stopLocked() }

    private fun stopLocked() {
        val playing = process ?: return
        process = null
        pipeline?.stop()
        pipeline = null
        val askedAt = System.nanoTime()
        playing.destroy()
        val wentQuietly = playing.waitFor(STOP_GRACE_MS, TimeUnit.MILLISECONDS)
        val gone = wentQuietly || playing.destroyForcibly().waitFor(KILL_WAIT_S, TimeUnit.SECONDS)
        val tookMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - askedAt)
        val how = if (wentQuietly) "when asked" else "killed, it was still there after ${STOP_GRACE_MS}ms"
        playedFrom?.let(doneWith)
        Diag.log("speakers", "$id: mpv ${playing.pid()} stopped in ${tookMs}ms ($how, gone=$gone)")
    }

    override val positionMs: Long? get() = seconds("time-pos")?.let { offsetMs + it + (pipeline?.skippedMs ?: 0) }

    override val durationMs: Long? get() = if (pipeline == null) seconds("duration") else sourceLengthMs

    private fun seconds(property: String): Long? = process?.let {
        ipc.property(property)?.jsonPrimitive?.doubleOrNull?.let { s -> (s * MS_PER_S).toLong() }
    }

    private companion object {
        const val MS_PER_S = 1_000
        const val US_PER_MS = 1_000L
        const val MPV_OWN_VOLUME = 100
        val PIPED_SOURCE = listOf(
            "--demuxer=rawaudio",
            "--demuxer-rawaudio-format=s16le",
            "--demuxer-rawaudio-rate=$SOUND_RATE",
            "--demuxer-rawaudio-channels=$SOUND_CHANNELS",
            "-",
        )
        const val SEEK_RECHECKS = 3
        const val SEEK_RECHECK_GAP_MS = 300L
        const val SEEK_NEAR_MS = 3_000L
        const val STOP_GRACE_MS = 500L
        const val KILL_WAIT_S = 2L
        const val LOG_LINES = 4
        const val FAILURE_CHARS = 300
        const val AUDIO_OUTPUT_FAILED = "Failed to initialize audio driver"
        const val PIPE_CANNOT_SEEK = "mpv reads the processed sound from a pipe it cannot seek in"
    }
}

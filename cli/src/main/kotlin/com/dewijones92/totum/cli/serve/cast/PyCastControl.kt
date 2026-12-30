package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.playback.cast.CastFormat
import com.dewijones92.totum.playback.cast.airplay.AirPlayFiles
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.CastReading
import com.dewijones92.totum.playback.cast.control.CastTrack
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.TakesFile
import com.dewijones92.totum.playback.cast.control.WhyItFailed
import kotlinx.coroutines.delay
import java.io.BufferedWriter
import java.io.IOException
import kotlin.concurrent.thread

private const val CHROMECAST_KIND = "Chromecast"

@Suppress("TooManyFunctions")
internal class PyCastControl(
    private val host: String,
    private val label: String,
    private val python: String = System.getenv("TOTUM_PYTHON") ?: "python3",
    private val helper: String = System.getenv("TOTUM_CAST_HELPER") ?: "/opt/totum/chromecast_helper.py",
    private val clock: () -> Long = System::currentTimeMillis,
    private val stateFile: java.io.File? = null,
    override val format: CastFormat = CastFormat.DASH,
    private val kind: String = CHROMECAST_KIND,
    override val keepsAddressesPrivate: Boolean = false,
) : CastControl {

    override val way: SendWay get() = if (kind == CHROMECAST_KIND) SendWay.CHROMECAST else SendWay.AIRPLAY

    override var onEnded: (failed: Boolean) -> Unit = {}

    override var onLost: (reason: String) -> Unit = {}

    @Volatile private var process: Process? = null

    @Volatile private var writer: BufferedWriter? = null

    @Volatile private var latest: CastReading? = null

    @Volatile private var ready = false

    @Volatile private var loaded = false

    @Volatile private var problem: String? = null

    @Volatile override var whyFailed: WhyItFailed? = null
        private set

    @Volatile private var loadedUrl: String? = null

    @Volatile private var deviceVolume: Int? = null

    @Volatile private var pictures = true

    override val listsCaptions: Boolean get() = kind == CHROMECAST_KIND

    @Volatile override var captionTracks: List<CastTrack> = emptyList()
        private set

    @Volatile override var activeCaption: Int? = null
        private set

    override var onTracks: () -> Unit = {}

    override fun takes(file: FileKind): TakesFile =
        if (kind == CHROMECAST_KIND) super.takes(file) else AirPlayFiles.takes(file)

    override var onSeekRefused: (positionMs: Long, why: String) -> Unit = { _, _ -> }

    override var onPlaysNow: (playing: Boolean) -> Unit = {}

    @Volatile override var model: String? = null
        private set

    override val showsPictures: Boolean get() = pictures

    override val showsStills: Boolean get() = kind == CHROMECAST_KIND

    @Synchronized
    private fun session(): BufferedWriter? {
        writer?.takeIf { process?.isAlive == true }?.let { return it }
        ready = false
        problem = null
        return try {
            val command = listOfNotNull(python, helper, host, stateFile?.path)
            val started = ProcessBuilder(command).start()
            process = started
            writer = started.outputStream.bufferedWriter()
            Diag.log("cast-target", "$label: helper ${started.pid()} started for $host")
            thread(name = "cast-reader-$label", isDaemon = true) { read(started) }
            thread(name = "cast-errors-$label", isDaemon = true) { logErrors(started) }
            writer
        } catch (e: IOException) {
            Diag.warn("cast-target", "$label: helper could not start ($python $helper)", e)
            problem = "the $kind helper could not start: ${e.message}"
            null
        }
    }

    /** Through the one log, which leaves out what is private, and not straight to the terminal. */
    private fun logErrors(started: Process) = try {
        started.errorStream.bufferedReader().forEachLine {
            Diag.warn("cast-target", "$label: helper ${started.pid()} says: $it")
        }
    } catch (e: IOException) {
        Diag.log("cast-target", "$label: helper ${started.pid()} was stopped while it spoke: ${e.message}")
    }

    private fun read(started: Process) {
        started.inputStream.bufferedReader().forEachLine { text -> handle(CastWire.parse(text), text) }
        val exit = started.waitFor()
        val wasLoaded = letGoOf(started)
        Diag.log("cast-target", "dewidebug $label: helper ${started.pid()} ended, exit $exit, wasLoaded=$wasLoaded")
        if (wasLoaded) onLost("the helper of $label ended by itself (exit $exit)")
    }

    @Synchronized
    private fun letGoOf(ended: Process): Boolean {
        if (process !== ended) return false
        process = null
        writer = null
        ready = false
        return loaded.also { loaded = false }
    }

    private fun handle(event: CastEvent?, text: String) {
        when (event) {
            is CastEvent.Ready -> ready(event)
            is CastEvent.Status -> status(event)
            is CastEvent.Volume -> {
                deviceVolume = event.percent
                Diag.log("cast-target", "$label: the device's volume is ${event.percent}%")
            }
            is CastEvent.Handback -> Diag.log(
                "cast-target",
                "$label: handed back, ${if (event.quit) "receiver app quit" else "left open"}: ${event.why}",
            )
            is CastEvent.Note -> Diag.log("cast-target", "$label: helper note: ${event.message}")
            is CastEvent.Tracks -> tracks(event)
            is CastEvent.Connection -> connection(event.state)
            is CastEvent.Failure -> {
                problem = event.message
                Diag.warn("cast-target", "$label: ${event.message}")
            }
            is CastEvent.SeekRefused -> seekRefused(event)
            null -> Diag.log("cast-target", "$label: unreadable helper line: ${text.take(LOGGED)}")
        }
    }

    private fun ready(event: CastEvent.Ready) {
        ready = true
        model = event.model
        event.video?.let { pictures = it }
        Diag.log(
            "cast-target",
            "$label: connected, ${event.name} (${event.model}), " +
                "pictures ${if (pictures) "accepted" else "not accepted"}",
        )
    }

    private fun seekRefused(event: CastEvent.SeekRefused) {
        Diag.warn(
            "cast-target",
            "dewidebug $label: the receiver did not take the seek to ${event.positionMs}ms: " +
                "${event.message}; telling the deck so its place follows the receiver again",
        )
        onSeekRefused(event.positionMs, event.message)
    }

    private fun tracks(event: CastEvent.Tracks) {
        captionTracks = event.tracks
        activeCaption = event.active.firstOrNull()
        val offered = event.tracks.joinToString { "${it.id}=${it.language ?: "?"}" }
        Diag.log(
            "cast-target",
            "dewidebug $label: the receiver offers ${event.tracks.size} caption track(s) [$offered], " +
                "showing ${activeCaption ?: "none"}",
        )
        onTracks()
    }

    private fun connection(state: String) {
        val lost = state in LOST_STATES
        Diag.log(
            "cast-target",
            "$label: connection $state" + if (lost) ", so the helper is dropped and Totum lets go of the TV" else ""
        )
        if (!lost) return
        ready = false
        loaded = false
        val gone = process
        process = null
        writer = null
        gone?.destroy()
        onLost("the connection to $label was $state")
    }

    private fun status(event: CastEvent.Status) {
        val playing = event.state == "PLAYING"
        val before = latest?.playsNow
        val now = CastReading(event.positionMs, event.durationMs, playing, clock(), paused = event.state == "PAUSED")
        latest = now
        now.playsNow?.takeIf { it != before }?.let(onPlaysNow)
        if (event.state == "IDLE" && loaded && event.idle != null) {
            if (!endsLoaded(event)) return
            val failed = event.idle == "ERROR"
            Diag.log("cast-target", "$label: idle (${event.idle}) after ${event.positionMs}ms, failed=$failed")
            loaded = false
            onEnded(failed)
        }
    }

    private fun endsLoaded(event: CastEvent.Status): Boolean {
        val mine = loadedUrl
        val matches = if (event.contentId != null) {
            event.contentId == mine
        } else {
            event.idle == "FINISHED" || event.idle == "ERROR"
        }
        if (!matches) {
            Diag.log(
                "cast-target",
                "$label: idle (${event.idle}) for ${event.contentId ?: "no media id"} is not the item loaded " +
                    "($mine); ignored",
            )
        }
        return matches
    }

    private fun send(text: String, spawn: Boolean = false): Boolean {
        val out = (if (spawn) session() else writer?.takeIf { process?.isAlive == true }) ?: return false
        return try {
            out.write(text)
            out.newLine()
            out.flush()
            true
        } catch (e: IOException) {
            Diag.warn("cast-target", "$label: could not send to the helper", e)
            false
        }
    }

    override fun load(url: String, contentType: String, title: String, startAtMs: Long, picture: Boolean) {
        val sent = sendLoad(url, CastWire.load(url, contentType, title, startAtMs))
        Diag.log("cast-target", "$label: load sent=$sent type=$contentType from=${startAtMs}ms \"$title\"")
        whyFailed = if (sent) null else notStarted()
        if (!sent) onEnded(true)
    }

    private fun notStarted() =
        WhyItFailed(problem ?: "the $kind helper does not run", reason = Reason.DID_NOT_CONNECT)

    @Synchronized
    private fun sendLoad(url: String, command: String): Boolean {
        latest = null
        captionTracks = emptyList()
        activeCaption = null
        loadedUrl = url
        problem = null
        loaded = true
        val sent = send(command, spawn = true)
        if (!sent) loaded = false
        return sent
    }

    override fun pause(paused: Boolean) {
        send(CastWire.pause(paused))
    }

    override fun seek(positionMs: Long) {
        val sent = send(CastWire.seek(positionMs))
        val log = "dewidebug $label: seek to ${positionMs}ms sent=$sent" +
            if (sent) "" else " (no helper is running, so the device was never asked)"
        if (sent) Diag.log("cast-target", log) else Diag.warn("cast-target", log)
    }

    override fun volume(percent: Int) {
        val sent = send(CastWire.volume(percent))
        if (!sent) Diag.warn("cast-target", "$label: volume $percent% was not sent, the helper is not running")
    }

    override fun volumeRefusal(): String? =
        if (writer != null && process?.isAlive == true) {
            null
        } else {
            "no connection to $label is open, so there is nowhere to send it"
        }

    override fun volumePercent(): Int? = deviceVolume

    override fun captions(trackId: Int?) {
        val sent = send(CastWire.captions(trackId))
        Diag.log("cast-target", "dewidebug $label: captions ${trackId ?: "off"} sent=$sent")
    }

    override fun stop() {
        val wasLoaded = loaded
        loaded = false
        if (wasLoaded) {
            send(CastWire.stop())
        } else {
            Diag.log("cast-target", "$label: stop not sent, nothing is loaded from Totum")
        }
        latest = null
    }

    override fun release() {
        loaded = false
        val sent = send(CastWire.release())
        Diag.log("cast-target", "$label: release sent=$sent (the TV quits the receiver app only if Totum launched it)")
    }

    override fun reading(): CastReading? = latest

    override suspend fun reachable(): Boolean {
        session() ?: return false
        repeat(READY_TRIES) {
            if (ready) return true
            if (problem != null) return false
            delay(READY_POLL_MS)
        }
        Diag.warn("cast-target", "$label: not connected after ${READY_TRIES * READY_POLL_MS / MS_PER_S}s")
        return false
    }

    private companion object {
        const val LOGGED = 200
        val LOST_STATES = setOf("LOST", "DISCONNECTED", "FAILED")
        const val READY_TRIES = 20
        const val READY_POLL_MS = 500L
        const val MS_PER_S = 1_000
    }
}

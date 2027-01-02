package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.CastReading
import com.dewijones92.totum.playback.cast.control.WhyItFailed
import java.io.IOException
import java.util.concurrent.Delayed
import java.util.concurrent.Executor
import java.util.concurrent.FutureTask
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

internal class FakeCastControl(
    override val format: CastFormat = CastFormat.HLS,
    private val refusal: String? = null,
    private var currentVolume: Int? = 40,
    private val pauseFails: Boolean = false,
    private val now: () -> Long = { 10_000L },
    override val whyFailed: WhyItFailed? = null,
    private val canStartPaused: Boolean = false,
) : CastControl {
    override var startsPaused: Boolean = false
        set(value) {
            field = value && canStartPaused
        }
    val calls = mutableListOf<String>()
    val pictures = mutableListOf<Boolean>()
    val whole = mutableListOf<CastLoad>()
    val rates = mutableListOf<Float>()
    var currentReading: CastReading? = null
    var onLoad: () -> Unit = {}

    override var onEnded: (failed: Boolean) -> Unit = {}
    override var onLost: (reason: String) -> Unit = {}
    override var onStartMissed: (wantedMs: Long) -> Unit = {}

    override fun load(url: String, contentType: String, title: String, startAtMs: Long, picture: Boolean) {
        calls += "load:$url|$contentType|$title|$startAtMs"
        pictures += picture
        onLoad()
    }

    override fun load(what: CastLoad) {
        whole += what
        super.load(what)
    }

    override fun pause(paused: Boolean) {
        if (pauseFails) throw IOException("the device did not answer")
        calls += "pause:$paused"
    }

    override fun seek(positionMs: Long) {
        calls += "seek:$positionMs"
        currentReading = currentReading?.movedTo(positionMs, now())
    }

    override fun volume(percent: Int) {
        currentVolume = percent
        calls += "volume:$percent"
    }

    override fun rate(rate: Float) {
        rates += rate
    }

    override fun volumeRefusal(): String? = refusal

    override fun volumePercent(): Int? = currentVolume

    override fun stop() {
        calls += "stop"
    }

    override fun release() {
        calls += "release"
    }

    override fun reading(): CastReading? = currentReading

    override suspend fun reachable(): Boolean = true
}

internal data class FakeItem(val id: String, val title: String, val durationMs: Long? = 120_000L)

private val directExecutor = Executor { it.run() }

internal fun bridge(
    urlFor: (FakeItem, CastControl) -> NearbyStream? = { item, _ ->
        NearbyStream("http://192.168.0.5:8765/c/${item.id}/hls.m3u8", direct = false, picture = true)
    },
    now: () -> Long = { 10_000L },
    io: Executor = directExecutor,
    onStateChanged: () -> Unit = {},
    onLost: (String) -> Unit = {},
    onVolumeChanged: (Int?) -> Unit = {},
    onStoppedThere: (Boolean) -> Unit = {},
    onRefused: (NearbyRefusal) -> Unit = {},
    onStartMissed: (String, Long) -> Unit = { _, _ -> },
    endsAtMs: (String) -> Long? = { null },
    leaveItsPieces: (String, Long) -> Long = { _, tvMs -> tvMs },
    startsAfresh: (String) -> Unit = {},
    sendings: (String) -> SendingRecorder? = { null },
    releaseItem: (String) -> Unit = {},
    clearBuffers: (String?) -> Unit = {},
    onPhotoFailed: () -> Unit = {},
    scheduler: ScheduledExecutorService? = null,
    pollIntervalMs: Long = CastControlBridge.POLL_INTERVAL_MS,
): CastControlBridge<FakeItem> = CastControlBridge(
    itemMeta = { NearbyItemMeta(it.id, it.title, it.durationMs) },
    urlFor = urlFor,
    onStateChanged = onStateChanged,
    onLost = onLost,
    onVolumeChanged = onVolumeChanged,
    onStoppedThere = onStoppedThere,
    onRefused = onRefused,
    onStartMissed = onStartMissed,
    endsAtMs = endsAtMs,
    leaveItsPieces = leaveItsPieces,
    startsAfresh = startsAfresh,
    sendings = sendings,
    releaseItem = releaseItem,
    clearBuffers = clearBuffers,
    onPhotoFailed = onPhotoFailed,
    now = now,
    io = io,
    scheduler = scheduler,
    pollIntervalMs = pollIntervalMs,
)

/** Asks the device only when a test says so, and only while the bridge wants it asked. */
internal class PollsByHand : ScheduledThreadPoolExecutor(1) {
    private val wanted = mutableListOf<Runnable>()

    val howMany: Int get() = wanted.size

    fun tick() = wanted.toList().forEach(Runnable::run)

    override fun scheduleWithFixedDelay(
        command: Runnable,
        initialDelay: Long,
        delay: Long,
        unit: TimeUnit,
    ): ScheduledFuture<*> {
        wanted += command
        return Asked { wanted -= command }
    }

    private class Asked(private val onCancel: () -> Unit) : FutureTask<Unit>({ }), ScheduledFuture<Unit> {
        override fun done() {
            if (isCancelled) onCancel()
        }

        override fun getDelay(unit: TimeUnit): Long = 0L

        override fun compareTo(other: Delayed): Int = 0
    }
}

internal fun FakeCastControl.hears(
    player: CastControlBridge<FakeItem>,
    positionMs: Long,
    durationMs: Long? = 120_000L,
) {
    currentReading = CastReading(positionMs, durationMs, playing = true, atMs = 10_000L)
    player.pollOnce()
}

internal fun CastControlBridge<FakeItem>.playsFromTheApp(id: String, startAtMs: Long = 0L) {
    setMediaItems(listOf(FakeItem(id, id)), startIndex = 0, startPositionMs = startAtMs)
    prepare()
    setPlayWhenReady(true)
}

internal val FakeCastControl.loads: List<String>
    get() = calls.filter { it.startsWith("load:") }.map { it.substringAfter("/c/").substringBefore("/") }

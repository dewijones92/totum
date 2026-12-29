package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.cli.serve.relay.SoundCut
import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.playback.VolumeBoost
import com.dewijones92.totum.playback.cast.CastFormat
import com.dewijones92.totum.playback.cast.CastItem
import com.dewijones92.totum.playback.cast.CastOutPaths
import com.dewijones92.totum.playback.cast.CastStep
import com.dewijones92.totum.playback.cast.CastStreamServer
import com.dewijones92.totum.playback.cast.CastTimeline
import com.dewijones92.totum.playback.cast.Http
import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.HttpRequest
import com.dewijones92.totum.playback.cast.LocalManifests
import com.dewijones92.totum.playback.cast.MediaTools
import com.dewijones92.totum.playback.cast.MemoryStore
import com.dewijones92.totum.playback.cast.OpenedCast
import com.dewijones92.totum.playback.cast.PatientUpstream
import com.dewijones92.totum.playback.cast.ScreenLink
import com.dewijones92.totum.playback.cast.SendingMemory
import com.dewijones92.totum.playback.cast.SendingWalk
import com.dewijones92.totum.playback.cast.UpstreamReply
import com.dewijones92.totum.playback.cast.WantedThere
import com.dewijones92.totum.polite.Politeness
import java.io.File
import java.util.concurrent.ConcurrentHashMap

internal class PiStreams(
    private val processed: ProcessedSound,
    private val base: String?,
    port: Int,
    private val relay: StreamRelay = StreamRelay(),
    tools: MediaTools? = null,
    private val liveHls: LiveHls? = null,
    upstream: (String, String?) -> UpstreamReply = PatientUpstream()::get,
    private val audioCache: SegmentCache? = null,
    private val mayAskYouTubeAgain: () -> Boolean = { true },
    lookMs: Long = CastStreamServer.LOOK_MS,
    refusals: MemoryStore? = null,
) {
    private class Playing(item: CastItem, val sound: SoundSettings) {
        @Volatile var walk: SendingWalk? = null
        val durationUs: Long? = item.durationMs?.let { it * MICROS_PER_MS }
    }

    private val tvs = PiCastTvs()
    private val playing = ConcurrentHashMap<String, Playing>()

    private val server = CastStreamServer(
        engines = { request ->
            val now = playing[request.mediaId]
            val source = locally(request.label, request.source)
            FfmpegAudioEngine(
                request.label,
                source,
                (now?.sound ?: SoundSettings()).copy(skipSilence = request.cuts),
                now?.durationUs,
                processed,
                if (request.cuts) null else audioCache?.open(request.label),
            ) { withdraw(source) }
        },
        skipSilence = { false },
        host = PiCastHost(base),
        tvs = tvs,
        tools = tools,
        port = port,
        alsoServes = { request -> lanCheck(request) ?: relay.handle(request) },
        upstream = upstream,
        lookMs = lookMs,
        memory = SendingMemory(refusals),
        boosts = { id -> (playing[id]?.sound ?: SoundSettings()).boost != VolumeBoost.OFF },
    )

    val available: Boolean get() = base != null

    val relayed: Int get() = relay.offered()

    fun start(): Int = server.start()

    fun serveScreens(screens: ScreenLink): Boolean {
        if (base == null) return false
        server.screens = screens
        val port = start()
        Diag.log("cast-target", "the browser page is served at ${base.trimEnd('/')}/ (listening on $port)")
        return true
    }

    fun walk(tv: PiCastTv, wanted: WantedThere, sound: SoundSettings): SendingWalk {
        val item = wanted.item
        val mine = Playing(item, sound)
        synchronized(playing) {
            tvs.expect(item.mediaId, tv)
            playing[item.mediaId] = mine
        }
        return server.walk(wanted).also {
            mine.walk = it
            Diag.log(
                "cast-target",
                "${tv.label}: ${item.mediaId} -> ${it.url ?: "given as it is"} for ${wanted.format.name} " +
                    "(uri=${shownHost(item.uri)} " +
                    "separateAudio=${item.separateAudioUrl != null} ladder=${item.ladder.size} " +
                    "listening=${item.listening})",
            )
        }
    }

    fun sendsPicture(url: String): Boolean? = server.sendsPicture(url)

    fun openForAnotherHost(
        tv: PiCastTv,
        item: CastItem,
        sound: SoundSettings,
        format: CastFormat = CastFormat.DASH,
    ): OpenedCast? {
        tvs.expect(item.mediaId, tv)
        playing[item.mediaId] = Playing(item, sound)
        return server.openFor(item, format).also {
            Diag.log(
                "cast-out",
                "dewidebug ${item.mediaId}: ${if (it == null) "no session opened" else "session opened"} " +
                    "for ${tv.label} as ${format.name} (uri=${shownHost(item.uri)} " +
                    "separateAudio=${item.separateAudioUrl != null} " +
                    "listening=${item.listening} sound=$sound)",
            )
        }
    }

    fun stepDown(mediaId: String): CastStep? = server.stepDown(mediaId)

    fun serveSession(request: HttpRequest): HttpReply = server.serve(request)

    fun timelineFor(mediaId: String): CastTimeline? = server.timelineFor(mediaId)

    /** For one that was made ready and is not played. The same item can be played by now, and that one stays. */
    fun letGo(walk: SendingWalk) {
        walk.letGo()
        synchronized(playing) {
            if (playing[walk.mediaId]?.walk !== walk) return
            playing.remove(walk.mediaId)
            tvs.forget(walk.mediaId)
        }
    }

    fun release(mediaId: String) {
        server.release(mediaId)
        playing.remove(mediaId)
        tvs.forget(mediaId)
    }

    fun givenAsItIs(label: String, url: String): String {
        val where = base ?: return url
        if (!relay.carries(url)) return url
        server.start()
        val relayed = "${where.trimEnd('/')}${relay.offer(label, url)}"
        Diag.log("cast-target", "$label: a YouTube stream the TV could not be given as a manifest is relayed by the Pi")
        return relayed
    }

    fun locally(label: String, url: String): String {
        if (LocalManifests.servesManifest(url)) {
            val videoId = url.substringAfter("/live/").substringBefore('?').removeSuffix(".mpd")
            liveHls?.urlFor(videoId)?.let { hls ->
                Diag.log("cast-target", "$label: a live stream, played from YouTube's own HLS manifest")
                return hls
            }
            Diag.log("cast-target", "$label: no HLS manifest for $videoId; playing Totum's DASH manifest instead")
            val loopback = "http://127.0.0.1:${server.start()}"
            val opened = server.relayLive(CastItem(label, url), loopback)
            Diag.log("cast-target", "$label: a live manifest, played from ${opened ?: "its own address"}")
            return opened ?: url
        }
        if (!relay.carries(url)) return url
        val listening = server.start()
        return "http://127.0.0.1:$listening${relay.offer(label, url)}"
    }

    fun forSpeaker(label: String, url: String): String =
        if (LocalManifests.isLive(url) || !relay.carriesSound(url)) {
            locally(label, url)
        } else {
            "http://127.0.0.1:${server.start()}${relay.offerSound(label, url, mayAskYouTubeAgain)}"
        }

    fun cutShort(address: String): SoundCut? = relay.tokenIn(address)?.let(relay::cutShort)

    fun withdraw(url: String) {
        relay.tokenIn(url)?.let(relay::withdraw)
    }

    private companion object {
        const val MICROS_PER_MS = 1_000L
    }
}

/** For a player that has ended or was stopped: whether its sound was cut short. Its relay place is free again. */
internal fun PiStreams.doneWith(address: String): SoundCut? = cutShort(address).also { withdraw(address) }

private fun lanCheck(request: HttpRequest): HttpReply? =
    if (request.path.substringBefore('?') == CastOutPaths.LAN_CHECK) {
        HttpReply.Bytes(Http.OK, "text/plain", CastOutPaths.LAN_CHECK_ANSWER.toByteArray())
    } else {
        null
    }

private const val HOST_SHOWN = 24

private fun shownHost(url: String): String =
    runCatching { java.net.URI(url).host }.getOrNull() ?: url.take(HOST_SHOWN)

internal fun piStreamsFromEnv(
    mediaTools: MediaTools,
    polite: Politeness,
    defaultPort: Int,
    audioCacheDir: File? = null,
    refusalsFile: File? = null,
): PiStreams = PiStreams(
    ProcessedSound(),
    System.getenv("TOTUM_CAST_BASE"),
    System.getenv("TOTUM_CAST_PORT")?.toIntOrNull() ?: defaultPort,
    tools = mediaTools,
    liveHls = YtDlpLiveHls(
        System.getenv("TOTUM_PYTHON") ?: "python3",
        System.getenv("TOTUM_JS_RUNTIME"),
        polite.gate,
        polite.botBackOff,
    ),
    audioCache = audioCacheDir?.let(SegmentCache::fromEnv),
    refusals = refusalsFile?.let(::FileMemoryStore),
    mayAskYouTubeAgain = { polite.botBackOff.allows("the rest of a sound that broke off") },
)

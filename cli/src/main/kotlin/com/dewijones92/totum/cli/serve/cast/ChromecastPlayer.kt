package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.cli.serve.power.DevicePower
import com.dewijones92.totum.cli.serve.power.WakeOnLan
import com.dewijones92.totum.cli.serve.targets.PlayRequest
import com.dewijones92.totum.cli.serve.targets.TargetLink
import com.dewijones92.totum.cli.serve.targets.TargetPlayer
import com.dewijones92.totum.cli.serve.targets.TellsWhatItSends
import com.dewijones92.totum.cli.serve.targets.withoutApiKeys
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.StillPictures
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetTrouble
import com.dewijones92.totum.data.targets.TroubleKind
import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.isStill
import com.dewijones92.totum.domain.pictureOf
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.domain.sending.showsCaptions
import com.dewijones92.totum.playback.cast.CaptionPick
import com.dewijones92.totum.playback.cast.CastFormat
import com.dewijones92.totum.playback.cast.CastItem
import com.dewijones92.totum.playback.cast.LocalManifests
import com.dewijones92.totum.playback.cast.SendingRecorder
import com.dewijones92.totum.playback.cast.SendingWalk
import com.dewijones92.totum.playback.cast.WantedThere
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.startedFromTheBeginning
import com.dewijones92.totum.playback.cast.plays
import com.dewijones92.totum.playback.cast.soundOnly
import kotlin.concurrent.thread

@Suppress("TooManyFunctions")
internal class ChromecastPlayer(
    private val label: String,
    private val control: CastControl,
    private val streams: PiStreams,
    private val wake: DevicePower? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    /** What tells its streams from those of every other device. Two devices can have one [label]. */
    private val receiver: String = label,
    private val watch: (check: () -> Boolean) -> Unit = ::watchWhileTrue,
) : TargetPlayer, TellsWhatItSends {

    private val tv = PiCastTv(label, screen = { control.screen }) { control.model }

    private val itemLock = Any()

    @Volatile private var rawUrl: String? = null

    @Volatile private var mediaId: String? = null

    @Volatile private var lastRequest: PlayRequest? = null

    @Volatile private var watching: Any? = null

    @Volatile private var liveNow = false

    @Volatile private var wantedCaptions: String? = null

    @Volatile private var sentCaptions: String? = null

    @Volatile private var unreachableWhy: String? = null

    override val notice: String? get() = tv.notice

    override fun tellsWhatItSendsTo(recorder: SendingRecorder) {
        tv.sendings = recorder
    }

    /** One device can be reached in more than one way, so this is asked again for each item. */
    private fun tellWhoItIs() {
        val named = control.screen
        val plays = (named ?: CastScreen.of(control.model)).plays(saidByIt = named != null)
        tv.sendings?.receiver { it.copy(way = control.way, model = control.model, plays = plays) }
    }

    override val failure: String? get() = unreachableWhy

    override val sourceUnreachable: Boolean get() = unreachableWhy != null

    override val addressRanOut: Boolean get() = control.whyFailed?.reason == Reason.ADDRESS_RAN_OUT

    override val outOfTouch: Boolean get() = control.outOfTouch

    override val live: Boolean get() = liveNow

    override val captionsOffered: List<String>
        get() = if (control.listsCaptions) {
            control.captionTracks.mapNotNull { it.language }.distinct()
        } else {
            captionsBeside.distinct()
        }

    override val captionsShown: String?
        get() = if (control.listsCaptions) {
            control.activeCaption?.let { id -> control.captionTracks.firstOrNull { it.id == id }?.language }
        } else {
            besideFor(sentCaptions)
        }

    override fun showCaptions(language: String?) {
        wantedCaptions = language
        if (control.listsCaptions) applyCaptions("asked for ${language ?: "off"}")
    }

    override fun captionsForTheNextStart(language: String?) {
        wantedCaptions = language
    }

    override val captionsWaitForANewStart: Boolean
        get() = !control.listsCaptions && !liveNow && besideFor(wantedCaptions) != besideFor(sentCaptions)

    /** The languages that lie beside the film, for a device that does not tell which ones it has. */
    private val captionsBeside: List<String>
        get() = lastRequest?.takeIf { it.picture && control.showsPictures && control.way.showsCaptions }
            ?.cast?.subtitles.orEmpty().mapNotNull { it.language }

    private fun besideFor(wanted: String?): String? {
        val offered = captionsBeside
        return wanted?.let { CaptionPick.shown(offered, it) }?.let(offered::get)
    }

    private fun applyCaptions(why: String) {
        val tracks = control.captionTracks
        val wanted = wantedCaptions
        if (tracks.isEmpty()) {
            Diag.log(
                "cast-target",
                "dewidebug $label: captions, $why: no track offered yet (wanted ${wanted ?: "off"})",
            )
            return
        }
        val chosen = wanted?.let { language ->
            CaptionPick.indexOf(
                tracks.map { CaptionPick.normal(it.language.orEmpty()) },
                listOf(CaptionPick.normal(language)),
            )?.let(tracks::get)
        }
        val active = control.activeCaption
        val verdict = when {
            chosen?.id == active -> "already right, nothing sent"
            chosen == null -> "none matches, switching them off"
            else -> "switching track ${chosen.id} (${chosen.language}) on"
        }
        Diag.log(
            "cast-target",
            "dewidebug $label: captions, $why: wanted ${wanted ?: "off"}, offered " +
                "[${tracks.joinToString { "${it.id}=${it.language ?: "?"}" }}], showing ${active ?: "none"}: $verdict",
        )
        if (chosen?.id != active) control.captions(chosen?.id)
    }

    override val power: TargetPower get() = wake?.power ?: TargetPower.ON

    private var lostHandler: (reason: String) -> Unit = {}

    @Volatile private var lastSeek: Pair<Long, Long>? = null

    @Volatile private var startMissed: String? = null

    init {
        wake?.usedWhile { lastRequest != null }
        control.onLost = { reason ->
            wake?.markAsleep()
            lostHandler(reason)
        }
        control.onTracks = { applyCaptions("the receiver listed its tracks") }
        control.onStartMissed = { tvMs ->
            startMissed = startedFromTheBeginning(label, sourceMs(tvMs)).also { tv.notice = it }
        }
        tv.onSourceUnreachable = ::sourceUnreachable
    }

    private fun sourceUnreachable(id: String, reason: String) {
        if (mediaId != id) {
            Diag.log(
                "cast-target",
                "dewidebug $label: $id's source is unreachable ($reason), but ${mediaId ?: "nothing"} is the " +
                    "loaded item now; left alone",
            )
            return
        }
        unreachableWhy = reason
        Diag.warn("cast-target", "$label: $id cannot be played, ending it as failed so the queue moves on: $reason")
        thread(name = "cast-source-unreachable", isDaemon = true) {
            synchronized(itemLock) {
                if (mediaId != id) return@thread
                watching = null
                control.stop()
            }
            control.onEnded(true)
        }
    }

    override var onEnded: (failed: Boolean) -> Unit
        get() = control.onEnded
        set(value) {
            control.onEnded = value
        }

    override var onLost: (reason: String) -> Unit
        get() = lostHandler
        set(value) {
            lostHandler = value
        }

    override var onSeekRefused: (positionMs: Long, why: String) -> Unit = { _, _ -> }
        set(value) {
            field = value
            control.onSeekRefused = { tvMs, why ->
                value(lastSeek?.takeIf { it.first == tvMs }?.second ?: tvMs, why)
            }
        }

    override var onPlaysNow: (playing: Boolean) -> Unit
        get() = control.onPlaysNow
        set(value) {
            control.onPlaysNow = value
        }

    override val playsNow: Boolean? get() = control.reading()?.playsNow

    override fun stepPictureDown(fromMs: Long?): String? = synchronized(itemLock) {
        val id = mediaId
        val request = lastRequest
        if (id == null || request == null) {
            Diag.log("cast-target", "dewidebug $label: asked to step the picture down, but nothing is loaded")
            return null
        }
        val step = streams.stepDown(id) ?: return null
        val at = fromMs ?: positionMs ?: request.startAtMs
        Diag.warn(
            "cast-target",
            "$label: the picture of ${request.title} stalled; sending ${step.toText} instead, from ${at}ms " +
                "(the deck's place=${fromMs ?: "not given"}, the receiver says ${positionMs ?: "unreadable"}ms, " +
                "was told to start at ${request.startAtMs}ms)",
        )
        play(request.copy(startAtMs = at))
        val note = "📉 $label's picture kept stalling, so it is now sent at ${step.toText}"
        tv.notice = note
        note
    }

    override fun play(request: PlayRequest) = synchronized(itemLock) {
        stop()
        lastRequest = request
        sentCaptions = wantedCaptions
        tv.notice = null
        unreachableWhy = null
        tellWhoItIs()
        if (request.still) return@synchronized playStill(request)
        val wanted = request.cast ?: CastItem(request.title, request.url, listening = !request.picture)
        liveNow = LocalManifests.isLive(wanted.uri)
        val named = wanted.copy(
            mediaId = "$receiver|${wanted.mediaId}",
            skipsSilence = request.sound.skipSilence,
            defaultSubtitleLanguage = sentCaptions,
        )
        val item = if (control.showsPictures && request.picture) named else named.soundOnly()
        val load = if (streams.available) walk(request, item).load(request.title, request.startAtMs) else null
        if (load != null) {
            mediaId = item.mediaId
            soundOnlyNote(request)
            control.load(load)
            if (load.file == null) watchTheCutEnd(item.mediaId)
        } else {
            loadAsItComes(request)
        }
    }

    private fun walk(request: PlayRequest, item: CastItem): SendingWalk {
        val format = control.format
        val wanted = WantedThere(
            item,
            receiver,
            format,
            takes = control,
            showsAPicture = { url -> sendsPicture(request, url, format) },
            goesOn = { isStillWanted(item.mediaId) },
        )
        return streams.walk(tv, wanted, request.sound)
    }

    private fun isStillWanted(id: String): Boolean {
        val wanted = mediaId == id
        if (wanted) watchTheCutEnd(id) else streams.release(id)
        return wanted
    }

    private fun playStill(request: PlayRequest) {
        Diag.log(
            "cast-target",
            "dewidebug $label: ${request.title} is a photo, loaded without a manifest or a start place " +
                "[showsStills=${control.showsStills}]",
        )
        loadAsItComes(request.copy(startAtMs = 0))
    }

    private fun loadAsItComes(request: PlayRequest) {
        val url = streams.givenAsItIs(label, request.url)
        if (control.keepsAddressesPrivate && url.withoutApiKeys() != url) {
            Diag.warn(
                "cast-target",
                "$label: no manifest could be built for ${request.title} and its own address carries a key " +
                    "(${hostOrPath(url)}); not handing it to a device that must not hold keys",
            )
            error("no stream could be built for $label, and the item's own address carries a key")
        }
        rawUrl = url.takeIf { it != request.url }
        Diag.log("cast-target", "$label: ${request.title} loaded as it comes (${hostOrPath(url)})")
        val type = contentTypeOf(request.url, request.picture, false)
        control.load(url, type, request.title, request.startAtMs, picture = type.startsWith("video/"))
    }

    private fun sendsPicture(request: PlayRequest, manifest: String, format: CastFormat): Boolean {
        val inTheStream = if (format == CastFormat.HLS) streams.sendsPicture(manifest) else null
        return inTheStream
            ?: (hasAPicture(request) || pictureOf(request.cast?.mediaId.orEmpty(), request.url) != Picture.NO)
    }

    override fun refuses(item: PlayableItem): String? =
        if (item.isStill && !control.showsStills) StillPictures.NO_STILLS else super.refuses(item)

    private fun soundOnlyNote(request: PlayRequest) {
        if (control.showsPictures || !request.picture || !hasAPicture(request)) return
        tv.notice = control.whySoundOnly ?: "🔈 $label plays the sound of this; it lists no video format it takes"
        mediaId?.let { id ->
            tv.sendings?.about(id) { copy(picture = Part.LeftOut(Why(Reason.PLAYS_SOUND_ONLY))) }
        }
        Diag.log("cast-target", "$label: ${request.title} has a picture, but the device takes sound only; ${tv.notice}")
    }

    private fun hasAPicture(request: PlayRequest): Boolean {
        val cast = request.cast
        val extension = request.url.substringBefore('?').substringAfterLast('.', "").lowercase()
        return cast?.ladder?.isNotEmpty() == true || cast?.separateAudioUrl != null ||
            extension in VIDEO_EXTENSIONS || request.url.contains("mime=video")
    }

    private fun watchTheCutEnd(id: String) {
        val timeline = streams.timelineFor(id)?.takeIf { it.cutsSilences } ?: return
        val mine = Any()
        watching = mine
        watch { watching !== mine || nudgedAtTheEnd(id, timeline.endTvUs) }
    }

    internal fun nudgedAtTheEnd(id: String, endTvUs: Long?): Boolean {
        if (mediaId != id || endTvUs == null) return false
        val reading = control.reading() ?: return false
        if (!reading.playing || reading.positionAt(clock()) * MICROS_PER_MS < endTvUs - SLACK_US) return false
        synchronized(itemLock) {
            if (mediaId != id || watching == null) {
                Diag.log(
                    "cast-target",
                    "$label: the cut audio of $id ended, but another item is loaded now; left alone"
                )
                return true
            }
            Diag.log(
                "cast-target",
                "$label: the cut audio ends at ${endTvUs / MICROS_PER_MS}ms on the TV (at " +
                    "${reading.positionAt(clock())}ms now); stopping the TV so the queue moves on",
            )
            watching = null
            control.stop()
        }
        control.onEnded(false)
        return true
    }

    override fun pause(paused: Boolean) = control.pause(paused)

    override fun seek(positionMs: Long) {
        val tvMs = timeline()?.tvFor(positionMs * MICROS_PER_MS)?.div(MICROS_PER_MS) ?: positionMs
        if (tvMs != positionMs) {
            Diag.log(
                "cast-target",
                "$label: seek to ${positionMs}ms of the source is ${tvMs}ms on the TV"
            )
        }
        lastSeek = tvMs to positionMs
        if (tv.notice == startMissed) tv.notice = null
        control.seek(tvMs)
    }

    override fun volume(percent: Int) = control.volume(percent)

    override fun volumeRefusal(): String? = control.volumeRefusal()

    override val volumePercent: Int? get() = control.volumePercent()

    override fun stop() = synchronized(itemLock) {
        watching = null
        liveNow = false
        control.stop()
        rawUrl?.let(streams::withdraw)
        rawUrl = null
        mediaId?.let(streams::release)
        mediaId = null
        lastRequest = null
    }

    override val positionMs: Long?
        get() = control.reading()?.positionAt(clock())?.let(::sourceMs)

    override val durationMs: Long?
        get() {
            val told = control.reading()?.durationMs ?: return null
            val cut = timeline() ?: return told
            return cut.sourceDurationMicros().takeIf { it > 0 }?.div(MICROS_PER_MS)
        }

    private fun sourceMs(tvMs: Long): Long =
        timeline()?.sourceFor(tvMs * MICROS_PER_MS)?.div(MICROS_PER_MS) ?: tvMs

    private fun timeline() = mediaId?.let(streams::timelineFor)?.takeIf { it.cutsSilences }

    private fun hostOrPath(url: String): String = runCatching { java.net.URI(url).host }.getOrNull() ?: "a file"

    private companion object {
        const val MICROS_PER_MS = 1_000L
        const val SLACK_US = 300_000L
        val VIDEO_EXTENSIONS = setOf("mp4", "m4v", "mkv", "webm", "mov", "avi", "ts")
    }
}

private const val WATCH_MS = 500L

private fun watchWhileTrue(check: () -> Boolean) {
    thread(name = "cast-end-watch", isDaemon = true) {
        while (!check()) Thread.sleep(WATCH_MS)
    }
}

private val STILL_TYPES = mapOf(
    "jpg" to "image/jpeg",
    "jpeg" to "image/jpeg",
    "png" to "image/png",
    "webp" to "image/webp",
    "gif" to "image/gif",
)

internal fun contentTypeOf(url: String, picture: Boolean, processed: Boolean): String {
    if (processed) return "audio/aac"
    val mime = Regex("""[?&]mime=([^&]+)""").find(url)?.groupValues?.get(1)?.replace("%2F", "/")
    if (mime != null) return mime
    val extension = url.substringBefore('?').substringAfterLast('.', "").lowercase()
    STILL_TYPES[extension]?.let { return it }
    return when (extension) {
        "mp3" -> "audio/mpeg"
        "m4a", "aac" -> "audio/mp4"
        "ogg", "opus" -> "audio/ogg"
        "webm" -> if (picture) "video/webm" else "audio/webm"
        "mkv" -> "video/x-matroska"
        else -> if (picture) "video/mp4" else "audio/mpeg"
    }
}

internal class CastLink(
    private val host: String,
    private val control: CastControl,
    private val wake: DevicePower? = null,
) : TargetLink {

    override val startsApp: Boolean get() = wake?.startsApp == true

    override val canSwitchOff: Boolean get() = wake?.canSwitchOff == true

    override val powerNote: String? get() = wake?.note

    override val power: TargetPower? get() = wake?.power

    override suspend fun switchOff(): String? =
        if (wake == null) "Totum has no way to switch it off" else wake.switchOff()

    @Volatile override var unreachable: TargetTrouble? = null
        private set

    override suspend fun connect(): String? {
        unreachable = null
        if (wake != null && !wake.ensureAwake()) {
            unreachable = TargetTrouble(TroubleKind.WONT_WAKE, reason = wake.failure)
            return null
        }
        val tries = if (wake?.sentWake == true) TRIES_AFTER_A_WAKE else 1
        repeat(tries) { attempt ->
            if (control.reachable()) return host
            Diag.log("cast-target", "$host: receiver not connected (try ${attempt + 1} of $tries)")
        }
        control.whyUnreachable?.let { reason ->
            Diag.warn("cast-target", "$host: not reachable because: $reason")
            unreachable = TargetTrouble(TroubleKind.WONT_WAKE, reason = reason)
        }
        return null
    }

    override suspend fun release() {
        Diag.log("cast-target", "$host: handing the TV back")
        control.release()
    }

    private companion object {
        const val TRIES_AFTER_A_WAKE = 2
    }
}

internal class KnownCasts(val name: String, val host: String, val mac: String? = null)

internal fun knownCastsFrom(spec: String?): List<KnownCasts> = spec.orEmpty().split(';').mapNotNull { pair ->
    val parts = pair.split('=', limit = 2)
    val name = parts.first().trim()
    val where = parts.getOrNull(1)?.substringBefore('@')?.trim().orEmpty()
    if (name.isEmpty() || where.isEmpty()) return@mapNotNull null
    val macText = parts[1].substringAfter('@', "").trim()
    val mac = macText.takeIf { it.isNotEmpty() }?.let { text ->
        WakeOnLan.parseMac(text)?.let(WakeOnLan::show).also {
            if (it == null) {
                Diag.warn(
                    "cast-target",
                    "$name: '$text' is not a MAC (aa:bb:cc:dd:ee:ff), so no wake-on-LAN"
                )
            }
        }
    }
    KnownCasts(name, where, mac)
}

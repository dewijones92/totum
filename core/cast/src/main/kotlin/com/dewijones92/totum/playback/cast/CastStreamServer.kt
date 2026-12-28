package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.PictureCeiling
import com.dewijones92.totum.domain.QualityLabel
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.domain.pictureAt
import com.dewijones92.totum.domain.sending.Made
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Shape
import com.dewijones92.totum.domain.sending.SoundOffer
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.playback.CastProblem
import com.dewijones92.totum.playback.cast.control.SoundChoice
import com.dewijones92.totum.playback.cast.control.TakesFiles
import com.dewijones92.totum.playback.cast.control.WhyItFailed
import com.dewijones92.totum.playback.isExpiredStatus
import java.io.File
import java.io.IOException
import java.net.URI
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

public class CastSubtitleSource(
    public val location: String,
    public val language: String?,
    public val label: String?,
)

public data class CastItem(
    public val mediaId: String,
    public val uri: String,
    public val separateAudioUrl: String? = null,
    public val listening: Boolean = false,
    public val skipsSilence: Boolean? = null,
    public val ladder: List<CastRung> = emptyList(),
    public val durationMs: Long? = null,
    public val subtitles: List<CastSubtitleSource> = emptyList(),
    public val defaultSubtitleLanguage: String? = null,
    /** Whether the item has one at all, also when only its sound is wanted. */
    public val picture: Picture = Picture.UNKNOWN,
)

public fun CastItem.soundOnly(): CastItem = copy(listening = true, ladder = emptyList())

public class OpenedCast(public val token: String, public val file: String)

public interface CastHostPort {
    public val vpnInTheWay: Boolean
    public fun baseUrl(port: Int): String?
    public fun hold(active: Boolean)
}

@Suppress("TooManyFunctions")
public class CastStreamServer(
    private val engines: AudioEngines,
    private val skipSilence: () -> Boolean,
    private val host: CastHostPort,
    private val tvs: CastTvPort,
    private val tools: MediaTools?,
    private val port: Int = DEFAULT_PORT,
    private val alsoServes: (HttpRequest) -> HttpReply? = { null },
    private val upstream: (String, String?) -> UpstreamReply = PatientUpstream()::get,
    private val refusals: CodecRefusals = CodecRefusals(),
    private val probeRung: (CastRung) -> StreamLayout = { rung ->
        StreamLayouts.probe { span -> Upstream.bytes(rung.url, span) }
    },
    private val later: (Long, () -> Unit) -> Unit = castLater("cast-server"),
    startWaitMs: Long = TvStartWatch.WAIT_MS,
    private val now: () -> Long = System::currentTimeMillis,
    sharesFrom: List<File> = emptyList(),
    private val ahead: (() -> Unit) -> Unit = { work -> thread(name = "cast-ahead", isDaemon = true) { work() } },
    private val subtitlesFrom: ((String, String?) -> UpstreamReply)? = null,
    private val lookMs: Long = LOOK_MS,
    private val boosts: (mediaId: String) -> Boolean = { false },
    private val memory: SendingMemory = SendingMemory(now = now),
    /** The source itself, never what is held of it here. */
    private val atTheSource: (String, String?) -> UpstreamReply = upstream,
) {
    private val videos = TvVideos(tvs)
    private val facts = SendingFacts(tvs)

    @Volatile
    public var onTvNotStarting: ((mediaId: String, step: CastStep) -> Unit)? = null

    private val startWatch = TvStartWatch(later, waitMs = startWaitMs, onStuck = ::tvNotStarting)
    private val codecSteps = ConcurrentHashMap<String, Int>()
    private val triedAfterwards = ConcurrentHashMap<String, Pair<String, VideoCodecFamily>>()
    private val heartbeating = AtomicBoolean(false)

    @Volatile
    public var screens: ScreenLink? = null

    private val server = CastHttpServer(
        handle = { request ->
            alsoServes(request) ?: live.replyTo(request) ?: relayedHls(request) ?: originals.replyTo(request)
                ?: sharedFile(request)
                ?: screens?.replyTo(request) ?: handle(request)
        },
        ownPageOnly = { request -> screens?.owns(request.path) == true },
    )

    public fun start(): Int = server.start(port)

    public fun serveScreens(): String? = boundBase()

    private fun boundBase(): String? = host.baseUrl(server.start(port))

    private val sessions = ConcurrentHashMap<String, Session>()
    private val kept = KeptStreams()
    private val latest = ConcurrentHashMap<String, Session>()
    private val live = LiveCasts()
    private val hlsCasts = HlsCasts(upstream, subtitlesFrom ?: upstream)
    private val files = SharedFiles(sharesFrom, now)
    private val holdingForFiles = AtomicBoolean(false)

    private fun sharedFile(request: HttpRequest): HttpReply? =
        files.replyTo(request)?.also { holdWhileFilesAreFetched() }

    private fun holdWhileFilesAreFetched() {
        if (!holdingForFiles.compareAndSet(false, true)) return
        host.hold(true)
        Diag.log(
            "cast",
            "dewidebug holding the phone awake while a shared file is fetched; released after " +
                "${FILES_QUIET_MS / MINUTE_MS} min with no request",
        )
        later(FILES_WATCH_MS) { releaseWhenFilesAreQuiet() }
    }

    private fun releaseWhenFilesAreQuiet() {
        val quietMs = now() - files.lastUsedAtMs
        when {
            !holdingForFiles.get() -> Unit
            quietMs < FILES_QUIET_MS -> later(FILES_WATCH_MS) { releaseWhenFilesAreQuiet() }
            sessions.isNotEmpty() || originals.inUse || hlsCasts.inUse -> {
                holdingForFiles.set(false)
                Diag.log(
                    "cast",
                    "dewidebug shared files quiet for ${quietMs / MINUTE_MS} min; a TV session still holds the phone",
                )
            }
            else -> {
                holdingForFiles.set(false)
                host.hold(false)
                Diag.log(
                    "cast",
                    "dewidebug shared files quiet for ${quietMs / MINUTE_MS} min (${files.held()} still shared); " +
                        "the phone may sleep",
                )
            }
        }
    }

    public fun shareMedia(file: File): String? {
        val base = boundBase() ?: run {
            Diag.warn(
                "cast",
                "dewidebug media ${file.name}: no address a speaker or TV can reach (not on Wi-Fi?); not shared",
            )
            return null
        }
        val url = files.open(file, base, random.token(), Sharing.MEDIA) ?: return null
        holdWhileFilesAreFetched()
        return url
    }

    public fun sharePicture(file: File): String? {
        val base = boundBase() ?: run {
            Diag.warn(
                "cast",
                "dewidebug picture ${file.name}: no address a screen can reach (not on Wi-Fi?); not shared",
            )
            return null
        }
        return files.open(file, base, random.token(), Sharing.PICTURE)
    }

    public fun timelineFor(mediaId: String): CastTimeline? = latest[mediaId]?.audio?.timeline

    private val ceilings = ConcurrentHashMap<String, PictureCeiling>()
    private val steppingDown = ConcurrentHashMap.newKeySet<String>()
    private val versions = ConcurrentHashMap<String, Int>()
    private val movingOn = ConcurrentHashMap.newKeySet<String>()
    private val soundOnlyNext = ConcurrentHashMap.newKeySet<String>()
    private val whyConverted = ConcurrentHashMap<String, Reason>()

    public fun stepDown(mediaId: String): CastStep? =
        lowerPicture(mediaId, "the TV keeps stalling") { Why(Reason.TOO_SLOW) }

    private fun lowerPicture(mediaId: String, because: String, tell: () -> Why?): CastStep? {
        val rungs = latest[mediaId]?.rungs
        val from = rungs?.rungs?.firstOrNull()?.first
        val lower = rungs?.nextCeiling()
        if (from == null || lower == null) {
            Diag.log(
                "cast",
                "$mediaId: $because, but there is no lower picture to send " +
                    "(sending ${from?.label ?: "no ladder picture"}; the pictures this TV could be sent: " +
                    "${rungs?.showableSummary() ?: "no session"}); it keeps going as it is",
            )
            return null
        }
        ceilings[mediaId] = lower
        steppingDown.add(mediaId)
        tell()?.let { tvs.sendings(mediaId)?.tryAnotherWay(mediaId, it) }
        Diag.warn(
            "cast",
            "$mediaId: stepping down from ${from.label}${from.fps?.let { " @${it}fps" }.orEmpty()} " +
                "to ${lower.text} because $because [ceiling now ${lower.text}]",
        )
        return CastStep(from.quality, lower.height, toFps = lower.fps)
    }

    private fun tvNotStarting(mediaId: String, token: String, waitedMs: Long) {
        val session = sessions[token]
        if (session == null || latest[mediaId] !== session) {
            Diag.log("cast", "$mediaId: the start watch for $token ended after ${waitedMs}ms but that session is gone")
            return
        }
        Diag.warn(
            "cast",
            "$mediaId: the TV fetched the picture ${waitedMs}ms ago and has asked for no sound since " +
                "(no audio/init.mp4, no segment, no media status)",
        )
        session.relay.noteInFlight()
        val handler = onTvNotStarting ?: run {
            Diag.log("cast", "$mediaId: nothing here can re-send it with another codec; leaving it as it is")
            return
        }
        stepDownCodec(mediaId, session) { Why(Reason.DID_NOT_START) }?.let { handler(mediaId, it) }
    }

    private fun stepDownCodec(mediaId: String, session: Session, tell: () -> Why?): CastStep? {
        val sent = session.rungs.rungs.firstOrNull()?.first
        val family = VideoCodecFamily.of(sent?.codec)
        val tv = session.tvScreen()
        if (sent == null || family == null) {
            Diag.log(
                "cast",
                "$mediaId: the picture did not start, but it is not a ladder rung with another codec to try"
            )
            return null
        }
        if (tv == null) {
            Diag.log("cast", "$mediaId: ${family.name} did not start, but no TV is connected to name the model")
            return null
        }
        val why = when {
            !refusals.leavesSomethingAfter(tv, family) -> "every codec ${tv.model} is thought to take has been tried"
            (codecSteps[mediaId] ?: 0) >= MAX_CODEC_STEPS -> "it has already been re-sent $MAX_CODEC_STEPS times"
            else -> null
        }
        if (why != null) {
            Diag.log("cast", "$mediaId: ${family.name} did not start on ${tv.model}, but it stays: $why")
            return null
        }
        val reduced = session.format.screenFor(refusals.appliedTo(tv).without(setOf(family)))
        val next = CastLadder.ranked(session.ladder, reduced, session.ceiling)
            .firstOrNull { VideoCodecFamily.of(it.codec) != family }
        if (next == null) {
            Diag.log(
                "cast",
                "$mediaId: ${family.name} did not start on ${tv.model}, but the offered pictures hold no other codec " +
                    "it can show (${session.rungs.showableSummary()}); it stays",
            )
            return null
        }
        val to = VideoCodecFamily.of(next.codec)
        refusals.tried(tv.model, family)
        codecSteps.merge(mediaId, 1, Int::plus)
        triedAfterwards[mediaId] = tv.model to family
        steppingDown.add(mediaId)
        tell()?.let { tvs.sendings(mediaId)?.tryAnotherWay(mediaId, it) }
        Diag.warn(
            "cast",
            "$mediaId: ${tv.model} did not start ${sent.label}; trying ${next.label} instead " +
                "(set aside so far: ${refusals.refusedFor(tv.model).joinToString { it.name }})",
        )
        return CastStep(sent.quality, next.height, toCodec = to, refusedCodec = family)
    }

    private fun anotherVersion(mediaId: String, tell: () -> Why?): CastStep? {
        val session = latest[mediaId] ?: return null
        val tried = versions[mediaId] ?: 0
        if (tried >= MAX_VERSIONS) {
            Diag.log("cast", "dewidebug $mediaId: $tried other versions were refused too; no more of them")
            return null
        }
        awaiting("the look at the versions of $mediaId", lookMs, letItFinish = true) { session.ready() }
        val step = stepDownCodec(mediaId, session, tell) ?: lowerPicture(mediaId, "the TV refused it", tell)
        return step?.also { versions[mediaId] = tried + 1 }
    }

    /** For a TV that is sent the item again and again, not way by way. Says in words what it gets the next time. */
    public fun refusedThere(mediaId: String): String? {
        val session = latest[mediaId]
        val trouble = sourceTrouble(mediaId)
        val why = when {
            session == null -> "nothing of it is served from here"
            !session.wasAskedFor -> "the TV fetched nothing of it, so it is no word about the format"
            trouble != null -> trouble.why
            session.item.listening || session.item.picture == Picture.NO -> "its sound alone was refused too"
            else -> null
        }
        if (why != null || session == null) {
            Diag.log("cast", "dewidebug $mediaId: the TV would not play it, and it is not sent another way: $why")
            return null
        }
        val step = anotherVersion(mediaId) { Why(Reason.REFUSED) }
        if (step != null) return listOfNotNull(step.toText, step.toCodec?.name).joinToString(" · ")
        soundOnlyNext.add(mediaId)
        steppingDown.add(mediaId)
        tvs.sendings(mediaId)?.tryAnotherWay(mediaId, Why(Reason.REFUSED))
        Diag.warn("cast", "dewidebug $mediaId: the TV refused every picture of it, so its sound goes alone")
        return "sound only"
    }

    /** For an error on the way: whether it is the source of what is sent, and not the TV. Asks it, so it can wait. */
    public fun sourceTrouble(mediaId: String): WhyItFailed? =
        latest[mediaId]?.let { ways.trouble(it.item, url = "") }

    public fun walk(wanted: WantedThere): SendingWalk = SendingWalk(wanted, ways, memory)

    public fun chooseSound(receiver: String, choice: SoundChoice): Unit = memory.choose(receiver, choice)

    private val ways: Ways = object : Ways {
        override fun look(wanted: WantedThere, item: CastItem, anyway: Boolean): Look =
            originals.look(item, wanted.receiver, boundBase(), wanted.takes, anyway)

        override fun give(look: Look.Whole, wanted: WantedThere): Original.Given {
            val mediaId = look.item.mediaId
            return originals.give(look, wanted.receiver, random.token(), again = mediaId in movingOn).also {
                latest.remove(mediaId)
                host.hold(true)
            }
        }

        override fun pieces(item: CastItem, format: CastFormat, why: Reason?): String? {
            if (why == null) whyConverted.remove(item.mediaId) else whyConverted[item.mediaId] = why
            return urlFor(item, format)
        }

        override fun anotherVersion(mediaId: String): Boolean =
            this@CastStreamServer.anotherVersion(mediaId) { null } != null

        override fun trouble(item: CastItem, url: String): WhyItFailed? {
            val address = item.separateAudioUrl?.takeIf { item.listening } ?: item.uri
            val sourceBroke = originals.brokeOff(url)
            return when {
                SourceGone.isGone(address) -> WhyItFailed(SourceGone.WORDS, reason = Reason.FILE_IS_GONE)
                !address.startsWith("http") || CastStreamServer.isAList(address) -> null
                else -> silentSource(address) ?: notReached("its source broke off").takeIf { sourceBroke }
            }
        }

        private fun notReached(why: String) = WhyItFailed(why, reason = Reason.SOURCE_NOT_REACHED)

        private fun silentSource(address: String): WhyItFailed? {
            val asked = awaiting("the question whether the source is still there", lookMs, letItFinish = true) {
                listOfNotNull(saidNoAt(address))
            }
            return if (asked == null) notReached("its source did not answer in time") else asked.firstOrNull()
        }

        private fun saidNoAt(address: String): WhyItFailed? = try {
            val reply = atTheSource(address, "bytes=0-0")
            reply.body().close()
            when {
                !reply.failed -> null
                isExpiredStatus(reply.status) ->
                    WhyItFailed("its address ran out (${reply.status})", reason = Reason.ADDRESS_RAN_OUT)
                else -> notReached("its source answers ${reply.status}")
            }
        } catch (e: IOException) {
            notReached("its source does not answer: ${e.message}")
        }

        override fun <T> movingOn(mediaId: String, why: Why, open: () -> T): T {
            tvs.sendings(mediaId)?.run {
                tryAnotherWay(mediaId, why)
                about(mediaId) { copy(without = emptyList(), soundOffer = null) }
            }
            movingOn.add(mediaId)
            return try {
                open()
            } finally {
                movingOn.remove(mediaId)
            }
        }

        override fun pictureLeftOut(mediaId: String, why: Why) = facts.about(mediaId) {
            copy(picture = Part.LeftOut(why))
        }

        override fun offer(mediaId: String, offer: SoundOffer) = facts.about(mediaId) { copy(soundOffer = offer) }
    }

    private fun beat() {
        sessions.values.forEach { it.relay.noteInFlight() }
        if (sessions.isEmpty()) heartbeating.set(false) else later(HEARTBEAT_MS) { beat() }
    }

    private val random = SecureRandom()
    private val reach = CastReach(tvs, vpnInTheWay = { host.vpnInTheWay })
    private val failures = CastFailures(tvs, now)
    private val originals = SentOriginals(tvs, reach, failures, boosts, skipSilence) { fetched ->
        OriginalCasts(upstream, lookMs, later, now, fetched)
    }

    @Suppress("TooManyFunctions", "LongParameterList")
    private inner class Session(
        val token: String,
        val item: CastItem,
        val videoUrl: String?,
        val audioSource: String,
        val ladder: List<CastRung>,
        val ceiling: PictureCeiling?,
        val format: CastFormat,
        val triedAfter: Pair<String, VideoCodecFamily>? = null,
    ) {
        fun tvScreen(): CastScreen? = tvs.current(item.mediaId)?.screen

        private fun screen() = format.screenFor(tvScreen()?.let(refusals::appliedTo))

        private fun fileScreen() = format.screenForFiles(tvScreen()?.let(refusals::appliedTo))

        val rungs = CastRungs(
            item.mediaId,
            onSent = { label -> if (latest[item.mediaId] === this) videos.sent(item.mediaId, label) },
            onFetching = { height ->
                ifLatest { facts.fetchesNow(item.mediaId, height) }
            },
        )

        val cuts = videoUrl == null && (item.skipsSilence ?: skipSilence())
        val audio = ProcessedAudio(
            engines.open(AudioRequest(item.mediaId, audioSource, "${item.mediaId}/$token", cuts)),
            "${item.mediaId}/$token",
            cuts,
        )
        val subtitles = if (cuts) {
            emptyList()
        } else {
            item.subtitles + fromTheFile(videoUrl, item.mediaId)
        }

        @Volatile var videoRequests = 0

        val relay = VideoRelay(upstream, RelayLog(item.mediaId, sink = { Diag.log("cast", it) }))

        @Volatile var layout: StreamLayout? = null

        @Volatile var remuxed: RemuxedVideo? = null

        @Volatile var videoFile: File? = null

        @Volatile private var videoReader = RangeReader { span -> Upstream.bytes(videoUrl.orEmpty(), span) }

        @Volatile var prepared = false

        private var repackagedWhole = false

        @Volatile private var unreachable: SourceUnreachable? = null

        @Volatile private var letGo = false

        @Volatile var wasAskedFor = false

        @Volatile private var soundKind: String? = null

        val meter = FetchedMeter(later, now) { soFar ->
            ifLatest { facts.about(item.mediaId) { copy(fetched = soFar) } }
        }

        /** An older session of the same item says nothing about it any more. */
        inline fun ifLatest(tell: () -> Unit) {
            if (latest[item.mediaId] === this) tell()
        }

        fun readyAhead() {
            if (letGo || prepared) return
            val began = now()
            runCatching { ready() }.fold(
                onSuccess = {
                    Diag.log("cast", "session $token: ready ${now() - began}ms after it was opened, before being asked")
                },
                onFailure = {
                    Diag.log(
                        "cast",
                        "session $token: not ready ahead of the first request (${it.message}) " +
                            "[after=${now() - began}ms letGo=$letGo]; the request tries again and says so if it fails",
                    )
                },
            )
        }

        @Synchronized
        fun ready() {
            if (prepared) return
            refuseIfUnreachable()
            audio.prepare()
            if (letGo) throw IOException("${item.mediaId} was let go while it was being made ready")
            videoUrl?.let(::pickVideo)
            refuseIfUnreachable()
            prepared = true
            ifLatest { facts.madeReady(item.mediaId, sentPicture(), sentSound()) }
            Diag.log(
                "cast",
                "session $token ready: ${item.mediaId} " +
                    "video=${rungs.describe() ?: layout?.describe() ?: remuxed?.describe ?: "none"} " +
                    "audio=processed ${audio.format.sampleRate}Hz ${audio.summary}",
            )
        }

        private fun sentPicture(): Part.Sent? {
            val rung = rungs.rungs.firstOrNull()
            val whole = layout
            val cut = remuxed
            return when {
                rung != null -> Part.Sent(
                    SendingFacts.shapeOf(rung.first.codec, rung.first.height, rung.second.container),
                    Made.AsItIs,
                )
                whole != null -> Part.Sent(
                    SendingFacts.shapeOf(whole.codecs, whole.height, whole.container),
                    if (repackagedWhole) Made.Repackaged(to = whole.container.name) else Made.AsItIs,
                )
                cut != null -> Part.Sent(
                    SendingFacts.shapeOf(cut.codecs, cut.height, Container.MP4),
                    Made.Repackaged(from = if (cut is MkvVideo) MKV else Container.MP4.name, to = Container.MP4.name),
                )
                else -> null
            }
        }

        private fun sentSound(): Part = Part.Sent(
            Shape(codec = "AAC", container = Container.MP4.name, channels = audio.format.channels),
            Made.Converted(
                from = Shape(codec = SendingFacts.nameOfSound(soundKind)),
                why = Why(
                    whyConverted[item.mediaId] ?: when {
                        boosts(item.mediaId) -> Reason.BOOST_IS_ON
                        cuts -> Reason.SILENCE_SKIPPING_IS_ON
                        else -> Reason.NEARLY_EVERY_DEVICE_PLAYS_IT
                    },
                ),
            ),
        )

        private fun refuseIfUnreachable() {
            unreachable?.let { throw it }
        }

        private fun pickVideo(url: String) {
            try {
                when {
                    !url.startsWith("http") -> localFile(File(pathOf(url)))
                    url.contains(YOUTUBE_STREAMS) && chooseRung(url) -> Unit
                    url.contains(YOUTUBE_STREAMS) ->
                        layout = StreamLayouts.probe { span -> Upstream.bytes(url, span) }
                            .takeIf { shows(it.codecs, it.height, it.container) }
                    else -> remoteFile(url)
                }
            } catch (e: UnreadableLayout) {
                refuse("in a format Totum cannot read for a TV", e.message ?: "unreadable", Reason.CANNOT_BE_READ)
            } catch (e: java.io.IOException) {
                soundOnlyOrUnreachable(url, e, "could not look for a picture")
            }
        }

        private fun soundOnlyOrUnreachable(url: String, e: IOException, what: String) {
            val cannotConnect = SourceReach.unreachable(url, e)
            if (cannotConnect != null && url == audioSource) {
                Diag.warn(
                    "cast",
                    "${item.mediaId}: $what and the sound comes from the same address, so there is nothing to " +
                        "play: ${cannotConnect.reason}",
                    e,
                )
                unreachable = cannotConnect
                throw cannotConnect
            }
            val why = if (cannotConnect != null) {
                "; the sound comes from another address, so it plays sound only"
            } else {
                "; sound only"
            }
            Diag.warn("cast", "${item.mediaId}: $what$why", e)
            val left = cannotConnect?.let { Why(Reason.SOURCE_NOT_REACHED, it.reason) }
                ?: CastFailures.whyOf(SourceGone.orSame(url, e))
            ifLatest { facts.picture(item.mediaId, Part.LeftOut(left)) }
        }

        private fun chooseRung(url: String): Boolean {
            if (ladder.isEmpty()) {
                Diag.log(
                    "cast",
                    "${item.mediaId}: no quality ladder came with this item, so the TV can be sent one picture " +
                        "only and a step-down has nowhere to go",
                )
            }
            return rungs.choose(url, ladder, screen(), ceiling, probeRung)
        }

        private fun remoteFile(url: String) {
            videoReader = RangeReader { span -> Upstream.bytes(url, span) }
            use(VideoProbe.of(videoReader, item.mediaId), file = null)
        }

        private fun localFile(source: File) {
            val started = System.currentTimeMillis()
            videoReader = RangeReader { span -> LocalRanges.bytes(source, span) }
            try {
                use(VideoProbe.of(videoReader, item.mediaId), file = source)
                val answer = if (remuxed == null && layout == null) {
                    "the downloaded file gives the TV no picture"
                } else {
                    "the downloaded file is cut for the TV as it asks, no repackaging first"
                }
                Diag.log(
                    "cast",
                    "${item.mediaId}: $answer (read in ${System.currentTimeMillis() - started}ms)",
                )
            } catch (e: UnreadableLayout) {
                wrappedWhole(source, e.message.orEmpty())
            }
        }

        private fun wrappedWhole(source: File, because: String): Boolean {
            Diag.warn(
                "cast",
                "${item.mediaId}: cannot cut the downloaded file as the TV asks ($because); repackaging it whole",
            )
            repackaging(percent = 0)
            repackagedWhole = true
            val whole = localVideo(source) ?: return false
            layout = whole.takeIf { shows(it.codecs, it.height) }
            return true
        }

        private fun repackaging(percent: Int) = ifLatest { facts.repackaging(item.mediaId, percent) }

        private fun use(found: FoundVideo, file: File?) {
            when (found) {
                is FoundVideo.Remuxed -> {
                    soundKind = found.video.sound
                    val family = VideoCodecFamily.of(found.video.codecs)
                    val showable = fileScreen()?.canDecode(found.video.codecs, found.video.height) ?: true
                    if (showable && family != null && !format.cutsFilesOf(family)) {
                        throw UnreadableLayout(
                            "${format.name} does not cut a ${family.name} file (${found.video.codecs}) into segments",
                        )
                    }
                    if (shows(found.video.codecs, found.video.height, forFile = true)) {
                        remuxed = found.video
                        Diag.log(
                            "cast",
                            "dewidebug ${item.mediaId}: ${format.name} cuts this ${family?.name ?: "unknown"} file " +
                                "(${found.video.codecs}) into segments for ${tvScreen()?.label ?: "an unknown screen"}",
                        )
                    }
                }
                is FoundVideo.Fragmented -> {
                    soundKind = found.sound
                    layout = found.layout
                        .takeIf { shows(it.codecs, it.height, it.container, forFile = true) }
                        ?.also { videoFile = file }
                }
                is FoundVideo.Unsendable -> {
                    soundKind = found.sound
                    if (file == null || !wrappedWhole(file, "it is in the ${found.container} container")) {
                        refuse(
                            "in the ${found.container} container, which Totum can't send",
                            "its bytes say ${found.container} with a video track; only a WebM, MP4 or MKV can be cut",
                            Reason.THIS_WAY_CANNOT_CARRY_IT,
                            Shape(container = found.container),
                        )
                    }
                }
                is FoundVideo.NoPicture -> noteNoPicture(found.why)
            }
        }

        private fun noteNoPicture(why: String) {
            Diag.log("cast", "${item.mediaId}: no picture to send the TV — $why; sound only, nothing refused")
            ifLatest { facts.picture(item.mediaId, Part.NotThere) }
        }

        private fun shows(
            codecs: String,
            height: Int?,
            container: Container? = null,
            forFile: Boolean = false,
        ): Boolean {
            val screen = if (forFile) fileScreen() else screen()
            val what = height?.let { QualityLabel.of(it, codecs).text } ?: VideoCodecFamily.of(codecs)?.name ?: codecs
            if (container != null && !format.carries(container)) {
                refuse(
                    "$what in ${container.name}",
                    "${format.name} cannot carry a $container file",
                    Reason.THIS_WAY_CANNOT_CARRY_IT,
                    SendingFacts.shapeOf(codecs, height, container),
                )
                return false
            }
            if (screen != null && !screen.canDecode(codecs, height)) {
                val tooBig = screen.canDecode(codecs, null)
                refuse(
                    what + screen.whatItShows?.let { "; it shows $it" }.orEmpty(),
                    "beyond ${screen.label}",
                    if (tooBig) Reason.CANNOT_PLAY_THIS_SIZE else Reason.CANNOT_PLAY_THIS_FORMAT,
                    SendingFacts.shapeOf(codecs, height, container),
                )
                return false
            }
            if (latest[item.mediaId] === this && height != null) {
                videos.sent(item.mediaId, QualityLabel.of(height, codecs))
            }
            return true
        }

        private fun refuse(what: String, why: String, reason: Reason, shape: Shape? = null) {
            videoFile = null
            ifLatest {
                videos.refused(item.mediaId, what)
                facts.picture(item.mediaId, Part.LeftOut(Why(reason), shape))
            }
            Diag.warn("cast", "${item.mediaId}: the TV gets sound only — its video is $what ($why)")
        }

        private fun localVideo(source: File): StreamLayout? {
            val tools = tools ?: return null
            val durationUs = audio.durationUs.takeIf { it != UNKNOWN_US }
            val remuxed = VideoRemux.videoOnly(tools, source, "${item.mediaId}/$token", durationUs, ::repackaging)
                ?: return null
            videoFile = remuxed
            return StreamLayouts.probe { span -> LocalRanges.bytes(remuxed, span) }
        }

        fun close() {
            letGo = true
            startWatch.forget(token)
            audio.close()
            relay.close()
        }

        fun audioPart(part: String): HttpReply? {
            ready()
            val bytes = when {
                part == "init.mp4" -> audio.init()
                part.endsWith(".m4s") -> soundSegment(part.removeSuffix(".m4s").toInt())
                else -> return null
            }
            return HttpReply.Bytes(Http.OK, AUDIO_MP4, bytes)
        }

        /** The boost can be switched while it plays, so each piece says why it was made. */
        private fun soundSegment(n: Int): ByteArray = try {
            audio.segment(n).also { ifLatest { facts.about(item.mediaId) { copy(sound = sentSound()) } } }
        } catch (e: IllegalStateException) {
            SoundDecoders.missing(e)?.let { mime ->
                Diag.warn("cast", "${item.mediaId}: this phone has no decoder for its sound ($mime); the strip says so")
                tvs.problem(CastProblem.SOUND_UNDECODABLE)
                ifLatest { facts.cannotFetch(item.mediaId, Why(Reason.SOUND_CANNOT_BE_DECODED, mime)) }
            }
            throw e
        }

        fun remuxedPart(part: String): HttpReply {
            ready()
            val source = remuxed
                ?: return HttpReply.Bytes(Http.NOT_FOUND, "text/plain", "no remuxed video".toByteArray())
            val bytes = if (part == "init.mp4") {
                source.init()
            } else {
                source.segment(part.removeSuffix(".m4s").toInt(), videoReader)
            }
            return HttpReply.Bytes(Http.OK, VIDEO_MP4, bytes)
        }

        @Volatile private var pictureBuilt = false

        @Volatile private var picture: HlsPicture? = null

        private fun processedSound(): CastAudio.Processed = CastAudio.Processed(
            initUrl = "audio/init.mp4",
            mediaTemplate = "audio/\$Number\$.m4s",
            sampleRate = audio.format.sampleRate,
            channels = audio.format.channels,
            codecs = audio.format.codecs,
            segmentSamples = audio.segmentSamples,
        )

        fun durationMs(): Long =
            audio.durationUs.takeIf { it != UNKNOWN_US }?.div(Http.MILLIS) ?: item.durationMs ?: 0L

        @Synchronized
        private fun hlsPicture(): HlsPicture? {
            ready()
            if (pictureBuilt) return picture
            pictureBuilt = true
            picture = try {
                castVideo()?.let(::hlsOf)
            } catch (e: UnreadableLayout) {
                refuse(
                    "in a layout ${format.name} cannot be cut from",
                    e.message ?: "unreadable",
                    Reason.CANNOT_BE_READ,
                )
                null
            } catch (e: IOException) {
                videoUrl?.let { soundOnlyOrUnreachable(it, e, "could not read the picture's index for HLS") }
                null
            }
            return picture
        }

        private fun hlsOf(video: CastVideo): HlsPicture = when (video) {
            is CastVideo.Segmented -> remuxedPicture(video)
            is CastVideo.Ladder -> rangedPicture(video.rungs.first())
            is CastVideo.Relayed -> rangedPicture(video)
        }

        private fun remuxedPicture(video: CastVideo.Segmented) = HlsPicture(
            video.codecs,
            video.width,
            video.height,
            DashManifest.bandwidthFor(video.height),
            HlsPlaylist.media(
                video.initUrl,
                null,
                video.timeline.mapIndexed { i, s ->
                    HlsSegment(video.mediaTemplate.replace("\$Number\$", "$i"), s.durationMs / MILLIS_D)
                },
            ),
        )

        private fun readerFor(url: String): RangeReader = rungNumber(url)
            ?.let { rungs.urlOf(it) }
            ?.let { source -> RangeReader { span -> Upstream.bytes(source, span) } }
            ?: videoReader

        private fun rangedPicture(video: CastVideo.Relayed): HlsPicture {
            val l = video.layout
            val segments = Sidx.read(readerFor(video.url).read(l.index), l.index.first)
            return HlsPicture(
                l.codecs,
                l.width ?: 0,
                l.height ?: 0,
                video.bandwidth,
                HlsPlaylist.media(
                    video.url,
                    l.init,
                    segments.map { HlsSegment(video.url, it.durationUs / MICROS_D, it.bytes) },
                ),
            )
        }

        fun sendsPicture(): Boolean = hlsPicture() != null

        private fun defaultSubtitleIndex(): Int? =
            HlsPlaylist.defaultSubtitleIndex(subtitles, item.defaultSubtitleLanguage)

        fun hls(what: String): String? {
            val picture = hlsPicture()
            val text = when {
                picture == null && what == CastFormat.HLS_VIDEO -> null
                picture == null -> soundPlaylist().also { logPlaylist(it, "sound only") }
                what == CastFormat.HLS.file -> {
                    val defaultSub = defaultSubtitleIndex()
                    HlsPlaylist.master(
                        picture,
                        processedSound(),
                        CastFormat.HLS_VIDEO,
                        CastFormat.HLS_SOUND,
                        subtitles = subtitles,
                        defaultSubtitleIndex = defaultSub,
                    ).also { logMaster(picture, defaultSub) }
                }
                what == CastFormat.HLS_VIDEO -> picture.playlist
                else -> soundPlaylist().also { logPlaylist(it, "its sound") }
            }
            return text
        }

        private fun logMaster(picture: HlsPicture, defaultSub: Int?) {
            val subsNote = if (subtitles.isNotEmpty()) {
                val langs = subtitles.joinToString { it.language ?: "und" }
                val picked = defaultSub?.let { subtitles[it].language ?: "#$it" } ?: "none"
                "; ${subtitles.size} subtitle track(s) [$langs] (default=$picked)"
            } else {
                ""
            }
            Diag.log(
                "cast",
                "${item.mediaId}: HLS master with a picture (${picture.codecs} ${picture.width}x${picture.height}, " +
                    "${picture.bandwidth / KBPS}kbps) and the processed sound$subsNote",
            )
        }

        private fun soundPlaylist(): String? =
            HlsPlaylist.sound(durationMs(), audio.segmentSamples, audio.format.sampleRate, "audio/init.mp4") {
                "audio/$it.m4s"
            }

        private fun logPlaylist(text: String?, what: String) {
            val segments = text?.lines()?.count { it.startsWith("#EXTINF") }
            val said = if (segments != null) "of $segments segment(s) for ${durationMs()}ms" else "refused: no length"
            Diag.log("cast", "${item.mediaId}: HLS playlist $said ($what)")
        }

        private fun castVideo(): CastVideo? {
            val ladder = rungs.rungs.mapIndexed { i, (rung, l) ->
                CastVideo.Relayed(l, "video/r$i.${l.container.ending}", DashManifest.bandwidthFor(rung.url, l.height))
            }
            if (ladder.isNotEmpty()) {
                Diag.log(
                    "cast",
                    "${item.mediaId}: ladder offered at " +
                        ladder.joinToString { "${it.layout.height}p=${it.bandwidth / KBPS}kbps" },
                )
            }
            return ladder.takeIf { it.isNotEmpty() }?.let { CastVideo.Ladder(it) }
                ?: layout?.let { CastVideo.Relayed(it, "video.${it.container.ending}") }
                ?: remuxed?.let {
                    CastVideo.Segmented(
                        it.codecs,
                        it.width,
                        it.height,
                        it.timeline,
                        "video/init.mp4",
                        "video/\$Number\$.m4s",
                    )
                }
        }

        fun manifest(): String {
            ready()
            return DashManifest.build(
                durationMs(),
                castVideo(),
                processedSound(),
                subtitles.mapIndexed { i, sub ->
                    CastSubtitle(
                        sub.language ?: "und",
                        "subtitles/$i.vtt",
                        sub.label ?: sub.language ?: "Subtitles",
                    )
                },
            )
        }
    }

    private data class Sources(
        val video: String?,
        val audio: String,
        val listening: Boolean,
        val ladder: List<CastRung> = emptyList(),
        val pictureWhy: String,
    )

    private fun Sources.pictureSoFar(item: CastItem): Part =
        if (video != null) Part.Unknown else SendingFacts.noPicture(item)

    private fun sourcesFor(item: CastItem): Sources? {
        val uri = item.uri
        val separateAudio = item.separateAudioUrl
        val listening = item.listening
        val why = givenAsItIs(uri, separateAudio, listening)
        if (why != null) {
            Diag.log("cast", "${item.mediaId}: $why; the receiver is given it as it is")
            facts.givenAsItIs(item.mediaId)
            return null
        }
        val verdict = pictureVerdict(uri)
        return when {
            separateAudio != null && !listening ->
                Sources(uri, separateAudio, listening, item.ladder, "a separate video stream with its own audio")
            !listening && verdict.mayCarry -> Sources(uri, uri, listening, pictureWhy = verdict.why)
            separateAudio != null -> Sources(null, separateAudio, listening, pictureWhy = "listening")
            else -> Sources(
                null,
                uri,
                listening,
                pictureWhy = if (listening) "listening (the picture is off by choice)" else verdict.why,
            )
        }
    }

    private val preparing = ConcurrentHashMap.newKeySet<String>()

    private fun fromTheFile(videoUrl: String?, mediaId: String): List<CastSubtitleSource> {
        val tools = tools ?: return emptyList()
        if (videoUrl?.startsWith("http") == true) {
            Diag.log(
                "cast",
                "$mediaId: a streamed file's own subtitle tracks cannot be pulled out without reading all of it, " +
                    "so only sidecar subtitle files reach the TV",
            )
        }
        val path = videoUrl?.takeIf { !it.startsWith("http") }?.let(::pathOf) ?: return emptyList()
        val file = File(path).takeIf(EmbeddedSubtitles::supports) ?: return emptyList()
        if (!EmbeddedSubtitles.isDone(tools, file)) {
            if (preparing.add(file.path)) {
                Diag.log(
                    "cast",
                    "dewidebug $mediaId: the film's own subtitles are not saved yet (${file.name}); " +
                        "saving them now in one pass for the next cast",
                )
                Thread(
                    {
                        try {
                            EmbeddedSubtitles.prepare(tools, file)
                        } finally {
                            preparing.remove(file.path)
                        }
                    },
                    "embedded-subs"
                )
                    .start()
            }
            return emptyList()
        }
        return EmbeddedSubtitles.kept(tools, file).map { kept ->
            CastSubtitleSource(kept.file.path, kept.language, null)
        }.also { Diag.log("cast", "$mediaId: ${it.size} subtitle track(s) from the film itself") }
    }

    public fun urlFor(item: CastItem, format: CastFormat = CastFormat.DASH): String? {
        if (!soundOnlyNext.remove(item.mediaId)) return pieces(item, format)
        return pieces(item.soundOnly(), format)
            ?.also { ways.pictureLeftOut(item.mediaId, Why(Reason.REFUSED)) }
    }

    private fun pieces(item: CastItem, format: CastFormat): String? {
        val manifest = LocalManifests.manifestAt(item.uri)
        if (manifest == null && HlsRelay.needs(item.uri)) return relayHls(item)
        val sources = if (manifest == null) sourcesFor(item) ?: return null else null
        val base = boundBase() ?: run {
            Diag.warn("cast", "${item.mediaId}: no address the TV can reach (not on Wi-Fi?); given as it is")
            noAddress(item)
            return null
        }
        if (manifest != null || sources == null) {
            server.start(port)
            host.hold(true)
            return manifest?.let { liveFor(item, it, base, format) }
        }
        return "$base/c/${open(item, sources, base, format)}/${format.file}"
    }

    private fun liveFor(item: CastItem, manifest: String, base: String, format: CastFormat): String? =
        if (format == CastFormat.DASH) {
            live.open(item.mediaId, manifest, base, random.token())
        } else {
            live.openAsHls(item, manifest, base, random.token())
                ?.also { facts.givenAsItIs(item.mediaId, relayed = true, again = item.mediaId in movingOn) }
        }

    internal fun originalFor(item: CastItem, owner: String, takes: TakesFiles): Original {
        val given = originals.open(item, owner, random.token(), boundBase(), takes)
        if (given is Original.Given) {
            latest.remove(item.mediaId)
            host.hold(true)
        }
        return given
    }

    private fun noAddress(item: CastItem) {
        reach.noAddress()
        facts.noAddress(item.mediaId)
    }

    public fun sendsPicture(url: String): Boolean? {
        val session = sessions[url.substringAfter("/c/", "").substringBefore('/')] ?: return null
        val startedAt = System.nanoTime()
        val sent = awaiting("the look for a picture in ${session.item.mediaId}", lookMs, letItFinish = true) {
            session.sendsPicture()
        }
        val tookMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
        Diag.log("cast", "${session.item.mediaId}: the look for a picture took ${tookMs}ms -> ${sent ?: "not known"}")
        return sent
    }

    public fun openFor(item: CastItem, format: CastFormat = CastFormat.DASH): OpenedCast? {
        if (LocalManifests.manifestAt(item.uri) != null) {
            Diag.log("cast", "${item.mediaId}: a live manifest is not opened for a session another host serves")
            return null
        }
        val sources = sourcesFor(item) ?: return null
        return OpenedCast(open(item, sources, "(session)", format), format.file)
    }

    public fun serve(request: HttpRequest): HttpReply = handle(request)

    public fun relayLive(item: CastItem, base: String): String? {
        val manifest = LocalManifests.manifestAt(item.uri) ?: return null
        server.start(port)
        return live.open(item.mediaId, manifest, base, random.token())
    }

    private fun relayHls(item: CastItem): String? {
        val base = boundBase() ?: run {
            Diag.warn("cast", "${item.mediaId}: no address the TV can reach (not on Wi-Fi?); given as it is")
            noAddress(item)
            return null
        }
        host.hold(true)
        val token = random.token()
        val meter = FetchedMeter(later, now) { soFar -> facts.about(item.mediaId) { copy(fetched = soFar) } }
        hlsCasts.open(item.mediaId, token, item.uri, meter, item.subtitles, item.durationMs)
        facts.givenAsItIs(item.mediaId, relayed = true)
        reach.handedOver(item.mediaId, token)
        val url = "$base/c/$token/${HlsRelay.ENTRY}"
        Diag.log(
            "cast",
            "dewidebug ${item.mediaId} -> $url: YouTube offers only an HLS manifest (${HlsRelay.hostOf(item.uri)}), " +
                "which a receiver cannot fetch (googlevideo sends no CORS for anything but YouTube's own pages); " +
                "Totum serves it and relays every playlist, segment and key itself " +
                "[listening=${item.listening} separateAudio=${item.separateAudioUrl != null} " +
                "ladder=${item.ladder.size} " +
                "captions=${item.subtitles.size}[${item.subtitles.joinToString { it.language ?: "und" }}] " +
                "durationMs=${item.durationMs ?: "unknown"}; the picture and sound are YouTube's, " +
                "so silence cutting and the boost do not apply and a sound-only request still carries the picture]",
        )
        return url
    }

    private fun relayedHls(request: HttpRequest): HttpReply? {
        val parts = request.path.substringBefore('?').trim('/').split('/')
        val cast = parts.getOrNull(1)?.let(hlsCasts::relayFor) ?: return null
        val mediaId = cast.mediaId
        val relay = cast.relay
        val what = parts.drop(2).joinToString("/")
        reach.reached(mediaId, request.from)
        if (!relay.lists(what)) return relay.unlisted(what, request.path)
        val reply = try {
            relay.reply(what, request.header("range"))
        } catch (e: IOException) {
            failures.failed(mediaId, what, e)
            throw e
        }
        val status = replyStatus(reply)
        when {
            status >= Http.CLIENT_ERROR -> {
                failures.failed(mediaId, what, SourceSaidNo(status))
                return reply
            }
            what == HlsRelay.ENTRY -> {
                failures.worked(mediaId)
                facts.fetched(mediaId, what)
            }
            else -> failures.goesOn(mediaId)
        }
        return cast.meter.counting(reply, request)
    }

    public fun release(mediaId: String) {
        val relayed = hlsCasts.release(mediaId)
        if (relayed > 0) Diag.log("cast", "$mediaId: released $relayed relayed HLS stream(s)")
        originals.release(mediaId)
        val mine = sessions.entries.filter { it.value.item.mediaId == mediaId }
        mine.forEach { (token, session) ->
            sessions.remove(token)
            kept.gone(token)
            session.close()
        }
        latest.remove(mediaId)
        whyConverted.remove(mediaId)
        videos.forget(mediaId)
        failures.forget(mediaId)
        // An item that steps down is let go only to be sent again, so what was tried stays told.
        if (mediaId !in steppingDown) tvs.sendings(mediaId)?.forget(mediaId)
        Diag.log("cast", "$mediaId: released ${mine.size} session(s)")
    }

    private fun open(item: CastItem, sources: Sources, base: String, format: CastFormat): String {
        server.start(port)
        val token = random.token()
        val again = item.mediaId in steppingDown || item.mediaId in movingOn
        val session = sessionFor(token, item, sources, format)
        facts.opened(item.mediaId, sources.pictureSoFar(item), again)
        sessions[token] = session
        latest[item.mediaId] = session
        kept.opened(token).mapNotNull { sessions.remove(it) }.forEach { left ->
            Diag.log("cast", "dewidebug ${left.item.mediaId}/${left.token}: closed to make room, not asked for lately")
            left.close()
        }
        host.hold(true)
        if (heartbeating.compareAndSet(false, true)) later(HEARTBEAT_MS) { beat() }
        val url = "$base/c/$token/${format.file}"
        reach.handedOver(item.mediaId, token)
        Diag.log(
            "cast",
            "${item.mediaId} -> $url (video=${if (sources.video != null) "passed through" else "none"}, " +
                "picture because ${sources.pictureWhy}, " +
                "audio=processed from ${if (sources.audio.startsWith("http")) "stream" else "disk"}, " +
                "listening=${sources.listening}, " +
                "silences ${if (session.audio.timeline.cutsSilences) "cut" else "kept"})",
        )
        ahead(session::readyAhead)
        return token
    }

    private fun sessionFor(token: String, item: CastItem, sources: Sources, format: CastFormat): Session {
        val reload = steppingDown.remove(item.mediaId)
        if (!reload) {
            ceilings.remove(item.mediaId)
            videos.forget(item.mediaId)
            codecSteps.remove(item.mediaId)
            triedAfterwards.remove(item.mediaId)
            versions.remove(item.mediaId)
        }
        return Session(
            token,
            item,
            sources.video,
            sources.audio,
            sources.ladder,
            ceilings[item.mediaId],
            format,
            triedAfterwards[item.mediaId].takeIf { reload },
        )
    }

    public fun stopAll() {
        refusals.forgetTentative()
        reach.clear()
        failures.clear()
        startWatch.clear()
        codecSteps.clear()
        triedAfterwards.clear()
        versions.clear()
        soundOnlyNext.clear()
        whyConverted.clear()
        live.clear()
        hlsCasts.clear()
        originals.clear()
        sessions.values.forEach { it.close() }
        sessions.clear()
        ceilings.clear()
        steppingDown.clear()
        kept.clear()
        latest.clear()
        videos.clear()
        if (screens == null) {
            server.stop()
        } else {
            Diag.log(
                "cast",
                "still serving the PC screen page; the server stays up"
            )
        }
        host.hold(false)
    }

    @Suppress("TooGenericExceptionCaught")
    private fun handle(request: HttpRequest): HttpReply {
        val parts = request.path.substringBefore('?').trim('/').split('/')
        val session = parts.getOrNull(1)?.let(sessions::get)
        if (parts.firstOrNull() != "c" || session == null) {
            Diag.log("cast", "${request.from} asked for ${request.path}: no such session")
            return HttpReply.Bytes(Http.NOT_FOUND, "text/plain", "no such cast".toByteArray())
        }
        kept.askedFor(session.token)
        session.wasAskedFor = true
        val what = parts.drop(2).joinToString("/")
        reach.reached(session.item.mediaId, request.from)
        val started = System.currentTimeMillis()
        val reply = try {
            replyFor(session, what, request) ?: return notFound()
        } catch (e: IOException) {
            noteFailure(session, what, e)
            throw e
        } catch (e: RuntimeException) {
            noteFailure(session, what, e)
            throw e
        }
        if (!isWholePicture(what)) {
            Diag.log(
                "cast",
                "${request.from} ${request.method} $what in ${System.currentTimeMillis() - started}ms"
            )
        }
        val answered = replyStatus(reply) < Http.CLIENT_ERROR
        if (answered) {
            if (CastFormat.isManifest(what) || what.startsWith("audio/")) failures.worked(session.item.mediaId)
            watchTheStart(session, what)
            session.ifLatest { facts.fetched(session.item.mediaId, what) }
        } else {
            Diag.warn(
                "cast",
                "${session.item.mediaId}: $what answered ${replyStatus(reply)}, so its step is not ticked off",
            )
        }
        return if (answered) session.meter.counting(reply, request) else reply
    }

    private fun watchTheStart(session: Session, what: String) {
        when {
            what.startsWith("audio/") -> {
                startWatch.soundFetched(session.token)
                session.triedAfter?.let { (model, family) -> refusals.worked(model, family) }
            }
            what.startsWith("video") && session.rungs.rungs.isNotEmpty() && onTvNotStarting != null ->
                startWatch.pictureFetched(session.item.mediaId, session.token)
        }
    }

    private fun replyFor(session: Session, what: String, request: HttpRequest): HttpReply? = when {
        what == CastFormat.DASH.file -> HttpReply.Bytes(Http.OK, Http.MPD, session.manifest().toByteArray())
        what == CastFormat.HLS.file || what == CastFormat.HLS_VIDEO || what == CastFormat.HLS_SOUND ->
            session.hls(what)?.let { HttpReply.Bytes(Http.OK, CastFormat.HLS_MIME, it.toByteArray()) }
        what.startsWith("video") -> videoPart(session, what, request.header("range"), request.method == "HEAD")
        what.startsWith("subtitles/") -> subtitle(session, what)
        what.startsWith("audio/") -> session.audioPart(what.removePrefix("audio/")) ?: notFound()
        else -> notFound()
    }

    private fun noteFailure(session: Session, what: String, cause: Throwable) {
        val ours = CastFormat.isManifest(what) || what.startsWith("audio/")
        if (!ours) return
        val unreachable = SourceReach.inChain(cause)
        when {
            unreachable != null -> failures.unreachable(session.item.mediaId, what, unreachable)
            SoundDecoders.missing(cause) == null ->
                failures.failed(session.item.mediaId, what, SourceGone.orSame(session.audioSource, cause))
        }
    }

    private fun subtitle(session: Session, what: String): HttpReply {
        val name = what.removePrefix("subtitles/")
        if (name.endsWith(".m3u8")) {
            val index = name.removeSuffix(".m3u8").toIntOrNull()
            val config = index?.let(session.subtitles::getOrNull) ?: return notFound()
            val known = session.durationMs().takeIf { it > 0 }
            val playlist = HlsPlaylist.subtitleMedia("$index.vtt", known)
            Diag.log(
                "cast",
                "dewidebug ${session.item.mediaId}: HLS subtitle playlist $index " +
                    "(${config.language ?: "no language"}) durationMs=${known ?: "unknown"}",
            )
            return HttpReply.Bytes(Http.OK, CastFormat.HLS_MIME, playlist.toByteArray(Charsets.UTF_8))
        }
        if (!name.endsWith(".vtt")) return notFound()
        val index = name.removeSuffix(".vtt").toIntOrNull()
        val config = index?.let(session.subtitles::getOrNull) ?: return notFound()
        return SubtitleFiles.reply(config, session.item.mediaId, subtitlesFrom ?: Upstream::get)
    }

    private fun videoPart(session: Session, what: String, range: String?, head: Boolean): HttpReply? = when {
        what.startsWith("video/r") -> rungNumber(what)?.let { i ->
            session.ready()
            session.rungs.urlOf(i)?.let { url ->
                session.rungs.fetched(i)
                session.relay.serve(url, range, head)
            }
        }
        what.startsWith("video/") -> session.remuxedPart(what.removePrefix("video/"))
        isWholePicture(what) -> session.videoFile?.let { file ->
            val n = ++session.videoRequests
            if (n <= VIDEO_LOG_FIRST || n % VIDEO_LOG_EVERY == 0) {
                Diag.log("cast", "video request #$n ($range) from the file ${file.name} (${file.length() / Http.KB}KB)")
            }
            LocalRanges.reply(file, range)
        }
            ?: session.videoUrl?.let { session.relay.serve(it, range, head) }
        else -> null
    }

    public companion object {
        private fun notFound() = HttpReply.Bytes(Http.NOT_FOUND, "text/plain", ByteArray(0))

        private fun rungNumber(address: String): Int? =
            address.removePrefix("video/r").substringBefore('.').toIntOrNull()

        private fun isWholePicture(what: String): Boolean = what.substringBefore('.') == "video"

        private data class PictureVerdict(val mayCarry: Boolean, val why: String)

        private fun pictureVerdict(uri: String): PictureVerdict {
            val picture = pictureAt(uri)
            val name = uri.substringBefore('?').substringBefore('#').substringAfterLast('/')
            return when {
                uri.contains(YOUTUBE_STREAMS) -> PictureVerdict(false, "a YouTube address that carries no picture")
                !uri.startsWith("http") -> PictureVerdict(true, "a file on the phone; its bytes will say ($name)")
                picture == Picture.NO -> PictureVerdict(false, "the file name says sound ($name)")
                picture == Picture.YES -> PictureVerdict(true, "the file name says video ($name)")
                else -> PictureVerdict(true, "the address names no file type ($name); its bytes will say")
            }
        }

        private fun givenAsItIs(uri: String, separateAudio: String?, listening: Boolean): String? = when {
            MANIFEST_HINTS.any(uri::contains) -> "a live or adaptive manifest"
            listening -> null
            separateAudio == null && uri.contains("googlevideo.com") && !uri.contains("mime=audio") ->
                "a single muxed stream"
            else -> null
        }

        internal fun isAList(uri: String): Boolean =
            MANIFEST_HINTS.any(uri::contains) || HlsRelay.needs(uri) || LocalManifests.isLive(uri)

        internal fun pathOf(url: String): String {
            if (!url.startsWith("file:")) return url
            return runCatching { URI(url).path }.getOrNull()?.takeIf { it.isNotEmpty() }
                ?: url.removePrefix("file://")
        }

        public const val DEFAULT_PORT: Int = 8765
        public const val LOOK_MS: Long = 3_000L
        private const val MAX_CODEC_STEPS = 2
        private const val MAX_VERSIONS = 3
        private const val HEARTBEAT_MS = 10_000L
        private const val MINUTE_MS = 60_000L
        internal const val FILES_QUIET_MS = 10 * MINUTE_MS
        private const val FILES_WATCH_MS = MINUTE_MS
        private const val VIDEO_LOG_FIRST = 3
        private const val VIDEO_LOG_EVERY = 25
        private val MANIFEST_HINTS = listOf(".m3u8", ".mpd", "/manifest/")
        private const val MKV = "MKV"
        private const val YOUTUBE_STREAMS = "googlevideo.com"
        private const val AUDIO_MP4 = "audio/mp4"
        private const val VIDEO_MP4 = "video/mp4"
    }
}

private fun SecureRandom.token(): String = ByteArray(
    TOKEN_BYTES
).also(::nextBytes).joinToString("") { "%02x".format(it) }

private const val TOKEN_BYTES = 8
private const val KBPS = 1000
private const val MILLIS_D = 1000.0
private const val MICROS_D = 1_000_000.0

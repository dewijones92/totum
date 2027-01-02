package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.PictureCeiling
import com.dewijones92.totum.domain.QualityLabel
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.domain.sending.Made
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.Shape
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.playback.CastProblem
import com.dewijones92.totum.playback.cast.control.SoundSent
import com.dewijones92.totum.playback.cast.control.TakesFiles
import com.dewijones92.totum.playback.cast.control.WhyItFailed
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
    /** Its sound stands in for a picture that is refused, so it keeps the length of the film. */
    public val neverCut: Boolean = false,
)

public fun CastItem.soundOnly(): CastItem = copy(listening = true, ladder = emptyList())

public class OpenedCast(public val token: String, public val file: String)

/** The sound that is made here for a device. [cuts] is null where silences are never cut, as beside a picture. */
public data class SoundGiven(public val isAskedFor: Boolean, public val cuts: Boolean?)

/** The captions that are written into what a device was sent, and which of them it shows. Null for none. */
public class CaptionsGiven(private val offered: List<CastSubtitleSource>, language: String?) {
    public val shown: Int? = shownFor(language)
    public fun shownFor(language: String?): Int? = HlsPlaylist.defaultSubtitleIndex(offered, language)
}

/** What a device has in hand of an item that this server sent it last. */
public interface WhatWasSent {
    /** What it has of its sound since it was sent or renewed. Null when none is made here. */
    public fun soundOf(mediaId: String): SoundGiven?

    /** Null where no other captions would come with a new sending: it has none, or it is told while it plays. */
    public fun captionsOf(mediaId: String): CaptionsGiven?

    /** For a device that is told to fetch the sound again: from now on it gets none that was made before. */
    public fun renewSound(mediaId: String)

    /** It is sent again only for a choice, so what was found out about its picture still counts. */
    public fun sameAgain(mediaId: String)
}

/** Hears of the first piece of sound a device asks for in what it was sent last. Called on the server's threads. */
public interface FirstSound {
    /** Before it is made. */
    public fun asked(mediaId: String)
    public fun given(mediaId: String)
}

/** Two facts, for the first piece that is asked for can fail, and then it is a later one that is given. */
private class FirstOfSound {
    val asked = AtomicBoolean(false)
    val given = AtomicBoolean(false)
}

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
    atTheSource: (String, String?) -> UpstreamReply = upstream,
    pictures: PictureEngines? = null,
    private val relayLimits: RelayLimits = RelayLimits(),
) : WhatWasSent {
    private val conversions = Conversions(pictures, now)

    /** What the last session measured on the way to this TV. */
    @Volatile
    private var linkKbps: Int? = null
    private val videos = TvVideos(tvs)
    private val facts = SendingFacts(tvs, boosts)
    private val inTheFilm = FilmSubtitles(tools)
    private val source = TheSource(atTheSource, lookMs)

    @Volatile
    public var onTvNotStarting: ((mediaId: String, step: CastStep) -> Unit)? = null

    /** What is made for this item comes too slowly. Sent again, it gets less. */
    @Volatile
    public var onFallingBehind: ((mediaId: String) -> Unit)? = null

    @Volatile
    public var firstSound: FirstSound? = null

    private val startWatch = TvStartWatch(later, waitMs = startWaitMs, onStuck = ::tvNotStarting)
    private val resent = SentOnceMore()
    private val heartbeating = AtomicBoolean(false)

    @Volatile
    public var screens: ScreenLink? = null

    private val server = CastHttpServer(
        handle = { request ->
            alsoServes(request) ?: withoutASession(request)
                ?: files.replyTo(request)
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
    private val files = FilesFetchedHere(
        SharedFiles(sharesFrom, now),
        host,
        later,
        now,
        baseUrl = ::boundBase,
        aTvPlays = { sessions.isNotEmpty() || originals.inUse || hlsCasts.inUse },
    )

    public fun shareMedia(file: File): String? = files.shareMedia(file, random.token())

    public fun sharePicture(file: File): String? = files.sharePicture(file, random.token())

    public fun timelineFor(mediaId: String): CastTimeline? =
        latest[mediaId]?.takeUnless { it.isLeft }?.audio?.timeline

    /**
     * The pieces it was sent so far are left, and it is sent again from where [tvMs] of them is in the source. That
     * place is returned. What follows is cut from there, so the timeline of the old pieces says nothing about it.
     */
    public fun leaveItsPieces(mediaId: String, tvMs: Long): Long {
        val sourceMs = timelineFor(mediaId)?.sourceFor(tvMs * Http.MILLIS)?.div(Http.MILLIS) ?: tvMs
        latest[mediaId]?.isLeft = true
        return sourceMs
    }

    override fun soundOf(mediaId: String): SoundGiven? =
        latest[mediaId]?.let { SoundGiven(it.firstOfSound.asked.get(), if (it.mayCut) it.cuts else null) }

    override fun renewSound(mediaId: String) {
        val session = latest[mediaId] ?: return
        session.audio.renew()
        session.firstOfSound = FirstOfSound()
    }

    override fun sameAgain(mediaId: String) {
        resent.steppingDown.add(mediaId)
        tvs.sendings(mediaId)?.tryAnotherWay(mediaId, why = null)
    }

    private val movingOn = ConcurrentHashMap.newKeySet<String>()
    private val whyConverted = ConcurrentHashMap<String, Reason>()

    /** For a stall. It is no refusal, so nothing is kept against the TV and no other way of sending is tried. */
    public fun stepDown(mediaId: String): CastStep? {
        val session = latest[mediaId]
        if (session?.rungs?.changesByItself() == true) return null
        session?.converted?.let {
            val lower = ConvertedShapes.below(it.shape)
            return lowerConverted(mediaId, it, lower, "the TV keeps stalling", Why(Reason.TOO_SLOW))
        }
        return lowerPicture(mediaId, "the TV keeps stalling", session?.relay?.measuredKbps()) { Why(Reason.TOO_SLOW) }
    }

    /** Null when it is the smallest already. A refusal goes [to] the lowest at once: one more try, and not two. */
    private fun lowerConverted(
        mediaId: String,
        sent: ConvertedPicture,
        to: Int? = ConvertedShapes.LOWEST,
        because: String = "the TV refused it",
        tell: Why? = null,
    ): CastStep? {
        val lower = to?.takeIf { it < sent.shape.rung }
        Diag.warn("cast", "dewidebug $mediaId: $because, converted to ${sent.shape}; next ${lower ?: "nothing"}")
        if (lower == null) return null
        resent.ceilings[mediaId] = PictureCeiling(lower)
        resent.steppingDown.add(mediaId)
        tell?.let { tvs.sendings(mediaId)?.tryAnotherWay(mediaId, it) }
        return CastStep(QualityLabel.of(sent.height, sent.codecs), lower)
    }

    private fun fallsBehind(session: Session, why: String) {
        val mediaId = session.item.mediaId
        val again = onFallingBehind
        val isOver = latest[mediaId] !== session
        Diag.warn("cast", "dewidebug $mediaId: $why [another took over=$isOver sent again=${again != null}]")
        if (isOver || again == null) return
        resent.steppingDown.add(mediaId)
        tvs.sendings(mediaId)?.tryAnotherWay(mediaId, Why(Reason.TOO_SLOW))
        again(mediaId)
    }

    private fun lowerPicture(mediaId: String, because: String, measured: Int? = null, tell: () -> Why?): CastStep? {
        val rungs = latest[mediaId]?.rungs
        val from = rungs?.rungs?.firstOrNull()?.first
        val lower = rungs?.nextCeiling(measured)
        if (from == null || lower == null) {
            Diag.log(
                "cast",
                "$mediaId: $because, but there is no lower picture to send " +
                    "(sending ${from?.label ?: "no ladder picture"}; the pictures this TV could be sent: " +
                    "${rungs?.showableSummary() ?: "no session"}); it keeps going as it is",
            )
            return null
        }
        resent.ceilings[mediaId] = lower
        resent.steppingDown.add(mediaId)
        tell()?.let { tvs.sendings(mediaId)?.tryAnotherWay(mediaId, it) }
        Diag.warn(
            "cast",
            "$mediaId: stepping down from ${from.label}${from.fps?.let { " @${it}fps" }.orEmpty()} " +
                "to ${lower.text} because $because [ceiling now ${lower.text}, " +
                "measured ${measured?.let { "${it}kbps" } ?: "nothing yet"}]",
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
            (resent.codecSteps[mediaId] ?: 0) >= MAX_CODEC_STEPS -> "it has already been re-sent $MAX_CODEC_STEPS times"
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
        resent.codecSteps.merge(mediaId, 1, Int::plus)
        resent.triedAfterwards[mediaId] = tv.model to family
        resent.steppingDown.add(mediaId)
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
        val tried = resent.versions[mediaId] ?: 0
        if (tried >= MAX_VERSIONS) {
            Diag.log("cast", "dewidebug $mediaId: $tried other versions were refused too; no more of them")
            return null
        }
        awaiting("the look at the versions of $mediaId", lookMs, letItFinish = true) { session.ready() }
        val step = stepDownCodec(mediaId, session, tell) ?: lowerPicture(mediaId, "the TV refused it", tell = tell)
        return step?.also { resent.versions[mediaId] = tried + 1 }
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
        convertedNext(session)?.let { return it }
        resent.soundOnly.add(mediaId)
        resent.steppingDown.add(mediaId)
        tvs.sendings(mediaId)?.tryAnotherWay(mediaId, Why(Reason.REFUSED))
        Diag.warn("cast", "dewidebug $mediaId: the TV refused every picture of it, so its sound goes alone")
        return "sound only"
    }

    private fun convertedNext(session: Session): String? {
        val item = session.item
        val sent = session.converted
        if (sent != null) {
            return lowerConverted(item.mediaId, sent, tell = Why(Reason.REFUSED))?.let { "converted" }
        }
        if (!session.hasAPicture || !conversions.canDo(item) || !resent.converted.add(item.mediaId)) return null
        resent.steppingDown.add(item.mediaId)
        tvs.sendings(item.mediaId)?.tryAnotherWay(item.mediaId, Why(Reason.REFUSED))
        Diag.warn("cast", "dewidebug ${item.mediaId}: the TV refused it as it is, so this phone converts it")
        return "converted"
    }

    /** For an error on the way: whether it is the source of what is sent, and not the TV. Asks it, so it can wait. */
    public fun sourceTrouble(mediaId: String): WhyItFailed? =
        latest[mediaId]?.let { ways.trouble(it.item, url = "") }

    public fun walk(wanted: WantedThere): SendingWalk = SendingWalk(wanted, ways, memory)

    public fun chooseSound(receiver: String, choice: SoundSent): Unit = memory.choose(receiver, choice)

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
            return pieces(item, format, hasAnotherWay = true)
        }

        override fun converts(item: CastItem): Boolean = conversions.canDo(item)

        override fun converted(item: CastItem, format: CastFormat, because: Reason, lower: Boolean): String? {
            val sent = latest[item.mediaId]?.converted
            val step = sent?.takeIf { lower }?.let { lowerConverted(item.mediaId, it) }
            if (lower && step == null) return null
            return pieces(item, format, hasAnotherWay = true, MayConvert(because))
        }

        override fun anotherVersion(mediaId: String): Boolean =
            this@CastStreamServer.anotherVersion(mediaId) { null } != null

        override fun trouble(item: CastItem, url: String): WhyItFailed? =
            source.trouble(item.separateAudioUrl?.takeIf { item.listening } ?: item.uri, originals.brokeOff(url))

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

        override fun tell(mediaId: String, facts: Sending.() -> Sending) =
            this@CastStreamServer.facts.about(mediaId, facts)
    }

    private fun beat() {
        sessions.values.forEach {
            it.relay.trimStale()
            it.relay.noteInFlight()
        }
        if (sessions.isEmpty()) heartbeating.set(false) else later(HEARTBEAT_MS) { beat() }
    }

    public fun heldRelayBytes(): Long = sessions.values.sumOf { it.relay.heldBytes() }

    public fun clearRelayBuffers(mediaId: String? = null) {
        sessions.values.forEach { session ->
            if (mediaId == null || session.item.mediaId == mediaId) session.relay.clearHeld()
        }
    }

    private val random = SecureRandom()
    private val reach = CastReach(tvs, vpnInTheWay = { host.vpnInTheWay })
    private val failures = CastFailures(tvs, now)
    private val originals = SentOriginals(tvs, reach, failures, boosts, skipSilence) { fetched ->
        OriginalCasts(upstream, lookMs, later, now, subtitlesFrom ?: upstream, fetched)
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
        private val hasAnotherWay: Boolean = false,
        private var mayConvert: MayConvert? = null,
    ) {
        fun tvScreen(): CastScreen? = tvs.current(item.mediaId)?.screen

        private fun screen() = format.screenFor(tvScreen()?.let(refusals::appliedTo))

        private fun fileScreen() = format.screenForFiles(tvScreen()?.let(refusals::appliedTo), hasAnotherWay)

        val rungs = CastRungs(
            item.mediaId,
            onSent = { label -> if (latest[item.mediaId] === this) videos.sent(item.mediaId, label) },
            onFetching = { height ->
                ifLatest { facts.fetchesNow(item.mediaId, height) }
            },
        )

        val mayCut = videoUrl == null && !item.neverCut
        val cuts = mayCut && (item.skipsSilence ?: skipSilence())
        private val sound = OrSilence(
            engines.open(AudioRequest(item.mediaId, audioSource, "${item.mediaId}/$token", cuts)),
            lastsUs = if (item.isStill) TimeUnit.MILLISECONDS.toMicros(Stills.LASTS_MS) else null,
        )
        val audio = ProcessedAudio(sound, "${item.mediaId}/$token", cuts)
        val subtitles = if (cuts) {
            emptyList()
        } else {
            item.subtitles + inTheFilm.inside(videoUrl, item.mediaId)
        }

        val mayBeConverted = mayConvert != null

        val hasAPicture: Boolean get() = remuxed != null || layout != null || rungs.rungs.isNotEmpty()

        @Volatile var videoRequests = 0

        val relay = VideoRelay(
            upstream,
            RelayLog(item.mediaId, sink = { Diag.log("cast", it) }),
            clock = now,
            limits = relayLimits,
        )

        @Volatile var layout: StreamLayout? = null

        @Volatile var remuxed: RemuxedVideo? = null

        val converted: ConvertedPicture? get() = remuxed as? ConvertedPicture

        @Volatile var videoFile: File? = null

        @Volatile private var videoReader = RangeReader { span -> Upstream.bytes(videoUrl.orEmpty(), span) }

        @Volatile var prepared = false

        private var repackagedWhole = false

        @Volatile private var unreachable: SourceUnreachable? = null

        @Volatile private var letGo = false

        @Volatile var wasAskedFor = false

        @Volatile var isLeft = false

        @Volatile var firstOfSound = FirstOfSound()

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
            val isAskedFor = mayConvert?.because != null
            videoUrl?.let { if (!isAskedFor) pickVideo(it) }
            refuseIfUnreachable()
            val because = mayConvert?.because
            because?.let(::convert)
            mayConvert = null
            val mayGoAsItIs = !isAskedFor && because == Reason.OFTEN_STAYS_BLACK
            if (mayGoAsItIs && !hasAPicture) videoUrl?.let(::pickVideo)
            sound.refuseUnless(hasAPicture)
            prepared = true
            ifLatest {
                val along = format.takesAlong(subtitles)
                facts.madeReady(item.mediaId, sentPicture(), sentSound(), captionsOn(), along)
            }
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
                cut is ConvertedPicture -> Part.Sent(
                    SendingFacts.shapeOf(cut.codecs, cut.height, Container.MP4),
                    Made.Converted(cut.sourceShape(), Why(convertedBecause)),
                )
                cut != null -> Part.Sent(
                    SendingFacts.shapeOf(cut.codecs, cut.height, Container.MP4),
                    Made.Repackaged(from = if (cut is MkvVideo) MKV else Container.MP4.name, to = Container.MP4.name),
                )
                else -> null
            }
        }

        private fun sentSound(): Part {
            if (sound.isSilent) return Part.NotThere
            return Part.Sent(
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
        }

        private var convertedBecause = Reason.UNKNOWN

        private fun convert(because: Reason) {
            val taken = screen()?.maxHeightOf(VideoCodecFamily.AVC) ?: FULL_HD
            val wanted = Conversions.Wanted(
                item.mediaId,
                label = "${item.mediaId}/$token",
                maxHeight = minOf(ceiling?.height ?: taken, taken),
                measuredKbps = linkKbps,
                soundUs = audio.durationUs.takeIf { it != UNKNOWN_US },
            )
            convertedBecause = because
            mayConvert = null
            try {
                val picture = conversions.ready(videoUrl.orEmpty(), wanted) { why -> fallsBehind(this, why) }
                remuxed = picture
                if (letGo) picture.close()
                ifLatest { videos.sent(item.mediaId, QualityLabel.of(picture.height, picture.codecs)) }
            } catch (e: CannotConvert) {
                val what = if (e.why == Reason.TOO_SLOW) "too much" else "in a form too odd"
                refuse("$what for this phone to convert", e.message.orEmpty(), e.why)
            }
        }

        private fun refuseIfUnreachable() {
            unreachable?.let { throw it }
        }

        private fun pickVideo(url: String) {
            try {
                when {
                    !url.startsWith("http") -> localFile(File(pathOf(url)))
                    AddressSays.isYouTubes(url) && chooseRung(url) -> Unit
                    AddressSays.isYouTubes(url) ->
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
                    useRemuxed(found.video)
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

        private fun useRemuxed(video: RemuxedVideo) {
            val family = VideoCodecFamily.of(video.codecs)
            val showable = fileScreen()?.canDecode(video.codecs, video.height) ?: true
            if (showable && family != null && !format.cutsFilesOf(family)) {
                throw UnreadableLayout(
                    "${format.name} does not cut a ${family.name} file (${video.codecs}) into segments",
                )
            }
            if (!shows(video.codecs, video.height, forFile = true)) return
            remuxed = video
            Diag.log(
                "cast",
                "dewidebug ${item.mediaId}: ${format.name} cuts this ${family?.name ?: "unknown"} file " +
                    "(${video.codecs}) into segments for ${tvScreen()?.label ?: "an unknown screen"}",
            )
        }

        private fun noteNoPicture(why: String) {
            Diag.log("cast", "${item.mediaId}: no picture to send the TV — $why; sound only, nothing refused")
            ifLatest { facts.picture(item.mediaId, Part.NotThere) }
        }

        private fun staysBlack(codecs: String): Boolean = mayConvert != null && DeepAvc.bitsOf(codecs) != null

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
            if (staysBlack(codecs)) {
                refuse(what, "hardly any TV shows it", Reason.OFTEN_STAYS_BLACK)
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
            if (mayConvert != null) {
                mayConvert = MayConvert(reason)
                Diag.log("cast", "dewidebug ${item.mediaId}: its video is $what ($why), so this phone converts it")
                return
            }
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
            videoReader = RangeReader { span -> LocalRanges.bytes(remuxed, span) }
            return StreamLayouts.probe { span -> LocalRanges.bytes(remuxed, span) }
        }

        fun close() {
            letGo = true
            startWatch.forget(token)
            relay.measuredKbps()?.let { linkKbps = it }
            converted?.close()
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
            val first = firstOfSound
            ifLatest { if (first.asked.compareAndSet(false, true)) firstSound?.asked(item.mediaId) }
            audio.segment(n).also {
                ifLatest {
                    facts.about(item.mediaId) { copy(sound = sentSound()) }
                    if (first.given.compareAndSet(false, true)) firstSound?.given(item.mediaId)
                }
            }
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

        private fun captionsOn(): CastSubtitleSource? =
            item.defaultSubtitleLanguage?.let { defaultSubtitleIndex() }?.let(subtitles::get)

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

    private fun sourcesFor(item: CastItem): Sources? =
        sourcesOf(item.lookedAt(lookMs)).also { if (it == null) facts.givenAsItIs(item) }

    public fun urlFor(item: CastItem, format: CastFormat = CastFormat.DASH): String? {
        if (!resent.goesWithoutPicture(item.mediaId)) {
            return pieces(item, format, mayConvert = conversions.allowedFor(item, resent.wasRefused(item.mediaId)))
        }
        return pieces(item.soundOnly(), format)
            ?.also { facts.about(item.mediaId) { copy(picture = Part.LeftOut(Why(Reason.REFUSED))) } }
    }

    private fun pieces(
        item: CastItem,
        format: CastFormat,
        hasAnotherWay: Boolean = false,
        mayConvert: MayConvert? = null,
    ): String? {
        val manifest = LocalManifests.manifestAt(item.uri)
        if (manifest == null && HlsRelay.needs(item.uri)) return relayHls(item, format)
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
        val told = sources.copy(hasAnotherWay = hasAnotherWay, mayConvert = mayConvert)
        return "$base/c/${open(item, told, base, format)}/${format.file}"
    }

    private fun liveFor(item: CastItem, manifest: String, base: String, format: CastFormat): String? {
        val url = if (format == CastFormat.DASH) {
            live.open(item.mediaId, manifest, base, random.token())
        } else {
            live.openAsHls(item, manifest, base, random.token())
        }
        return url?.also { facts.givenAsItIs(item, relayed = true, again = item.mediaId in movingOn) }
    }

    internal fun originalFor(item: CastItem, owner: String, takes: TakesFiles): Original {
        val given = originals.open(item, owner, random.token(), boundBase(), takes)
        if (given is Original.Given) {
            latest.remove(item.mediaId)
            host.hold(true)
        }
        return given
    }

    public fun boostSwitched(mediaId: String): Unit = facts.boostSwitched(mediaId)

    override fun captionsOf(mediaId: String): CaptionsGiven? {
        val session = latest[mediaId] ?: return originals.captionsOf(mediaId) ?: hlsCasts.captionsOf(mediaId)
        return CaptionsGiven(session.subtitles, session.item.defaultSubtitleLanguage)
            .takeIf { session.format != CastFormat.DASH && session.videoUrl != null && session.subtitles.isNotEmpty() }
    }

    private fun noAddress(item: CastItem) {
        reach.noAddress()
        facts.noAddress(item.mediaId)
    }

    public fun sendsPicture(url: String): Boolean? {
        val session = sessions[url.substringAfter("/c/", "").substringBefore('/')] ?: return null
        val startedAt = System.nanoTime()
        val waitMs = if (session.mayBeConverted) maxOf(lookMs, CONVERT_MS) else lookMs
        val sent = awaiting("the look for a picture in ${session.item.mediaId}", waitMs, letItFinish = true) {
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

    public fun serve(request: HttpRequest): HttpReply = withoutASession(request) ?: handle(request)

    private fun withoutASession(request: HttpRequest): HttpReply? =
        live.replyTo(request) ?: relayedHls(request) ?: originals.replyTo(request)

    public fun relayLive(item: CastItem, base: String): String? {
        val manifest = LocalManifests.manifestAt(item.uri) ?: return null
        server.start(port)
        return live.open(item.mediaId, manifest, base, random.token())
    }

    private fun relayHls(item: CastItem, format: CastFormat): String? {
        val base = boundBase() ?: run {
            Diag.warn("cast", "${item.mediaId}: no address the TV can reach (not on Wi-Fi?); given as it is")
            noAddress(item)
            return null
        }
        host.hold(true)
        val token = random.token()
        val meter = FetchedMeter(later, now) { soFar -> facts.about(item.mediaId) { copy(fetched = soFar) } }
        hlsCasts.open(item, token, meter, toldWhileItPlays = format == CastFormat.DASH)
        latest.remove(item.mediaId)
        facts.givenAsItIs(item, relayed = true, captions = format.takesAlong(item.subtitles))
        reach.handedOver(item.mediaId, token)
        val url = "$base/c/$token/${HlsRelay.ENTRY}"
        Diag.log(
            "cast",
            "dewidebug ${item.mediaId} -> $url: ${HlsRelay.whyRelayed(item)}",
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
                if (relay.leavesCaptionsOut) facts.captionsAreLeftOut(cast.item)
            }
            else -> {
                failures.goesOn(mediaId)
                if (SubtitleFiles.isText(what)) facts.fetched(mediaId, what)
            }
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
        if (mediaId !in resent.steppingDown) tvs.sendings(mediaId)?.forget(mediaId)
        Diag.log("cast", "$mediaId: released ${mine.size} session(s)")
    }

    private fun open(item: CastItem, sources: Sources, base: String, format: CastFormat): String {
        server.start(port)
        val token = random.token()
        val again = item.mediaId in resent.steppingDown || item.mediaId in movingOn
        // Two converters at once would make each other too slow, and a phone has few codecs.
        if (again) latest[item.mediaId]?.converted?.close()
        val session = sessionFor(token, item, sources, format)
        facts.opened(item.mediaId, sources.pictureSoFar(item), again)
        sessions[token] = session
        latest[item.mediaId] = session
        sessions.values.forEach { other ->
            if (other !== session && other.item.mediaId == item.mediaId) other.relay.clearHeld()
        }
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
        val reload = resent.isWhatOpens(item.mediaId)
        if (!reload) videos.forget(item.mediaId)
        return Session(
            token,
            item,
            sources.video,
            sources.audio,
            sources.ladder,
            resent.ceilings[item.mediaId],
            format,
            resent.triedAfterwards[item.mediaId].takeIf { reload },
            sources.hasAnotherWay,
            sources.mayConvert,
        )
    }

    public fun stopAll() {
        refusals.forgetTentative()
        reach.clear()
        failures.clear()
        startWatch.clear()
        resent.clear()
        conversions.clear()
        linkKbps = null
        whyConverted.clear()
        live.clear()
        hlsCasts.clear()
        originals.clear()
        sessions.values.forEach { it.close() }
        sessions.clear()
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
        what.startsWith("subtitles/") -> SubtitleFiles.part(
            what.removePrefix("subtitles/"),
            session.item.mediaId,
            session.subtitles,
            session.durationMs(),
            subtitlesFrom ?: Upstream::get,
        ) ?: notFound()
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

    private fun videoPart(session: Session, what: String, range: String?, head: Boolean): HttpReply? {
        sessions.values.forEach { other -> if (other !== session) other.relay.clearHeld() }
        return when {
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
                    Diag.log(
                        "cast",
                        "video request #$n ($range) from the file ${file.name} (${file.length() / Http.KB}KB)",
                    )
                }
                LocalRanges.reply(file, range)
            }
                ?: session.videoUrl?.let { session.relay.serve(it, range, head) }
            else -> null
        }
    }

    public companion object {
        private fun notFound() = HttpReply.Bytes(Http.NOT_FOUND, "text/plain", ByteArray(0))

        private fun rungNumber(address: String): Int? =
            address.removePrefix("video/r").substringBefore('.').toIntOrNull()

        private fun isWholePicture(what: String): Boolean = what.substringBefore('.') == "video"

        internal fun pathOf(url: String): String {
            if (!url.startsWith("file:")) return url
            return runCatching { URI(url).path }.getOrNull()?.takeIf { it.isNotEmpty() }
                ?: url.removePrefix("file://")
        }

        public const val DEFAULT_PORT: Int = 8765
        public const val LOOK_MS: Long = 3_000L

        /** Its first piece is made before the device gets the address, at most three times over. */
        private const val CONVERT_MS: Long = 15_000L
        private const val FULL_HD = 1080
        private const val MAX_CODEC_STEPS = 2
        private const val MAX_VERSIONS = 3
        private const val HEARTBEAT_MS = 10_000L
        private const val VIDEO_LOG_FIRST = 3
        private const val VIDEO_LOG_EVERY = 25
        private const val MKV = "MKV"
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

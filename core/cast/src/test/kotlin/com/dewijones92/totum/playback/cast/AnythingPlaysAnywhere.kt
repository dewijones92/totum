package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.playback.cast.airplay.AirPlayFiles
import com.dewijones92.totum.playback.cast.control.CannotPlay
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.FileFacts
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.NextWay
import com.dewijones92.totum.playback.cast.control.NoOriginal
import com.dewijones92.totum.playback.cast.control.SinkList
import com.dewijones92.totum.playback.cast.control.Sounds
import com.dewijones92.totum.playback.cast.control.Takes
import com.dewijones92.totum.playback.cast.control.TakesFile
import com.dewijones92.totum.playback.cast.control.TakesFiles
import com.dewijones92.totum.playback.cast.control.WhyItFailed
import java.io.InputStream

/** A kind of media, as the server finds it when it looks at the file. */
internal data class Media(
    val name: String,
    val kind: FileKind,
    val cutUp: Boolean = true,
    val onTheWeb: Boolean = false,
    val apart: Boolean = false,
    val otherVersions: List<VideoCodecFamily> = emptyList(),
    val listening: Boolean = false,
    /** That are switched on. */
    val captions: List<CastSubtitleSource> = emptyList(),
    /** Whether this phone converts its picture fast enough. */
    val keepsUp: Boolean = true,
) {
    val family: VideoCodecFamily? get() = VideoCodecFamily.of(kind.codec)
    val hasPicture: Boolean get() = kind.picture && !listening
}

/** A kind of device: what it says of itself, and what it really does with what it is given. */
internal data class There(
    val name: String,
    val format: CastFormat,
    val takes: TakesFiles,
    val playsFile: (FileKind) -> Boolean,
    val shows: Set<VideoCodecFamily>,
    val playsPieces: Boolean = true,
    /** The Pi converts no picture, a phone does. */
    val fromAPhone: Boolean = true,
    /** What it says of a file that it plays in part. */
    val cannot: (FileKind) -> List<CannotPlay> = { emptyList() },
) {
    fun plays(sent: Sent): Boolean = when {
        sent.file == null -> playsPieces && (sent.converted == null || VideoCodecFamily.AVC in shows)
        playsFile(sent.file) -> true
        else -> sent.whatPlays && cannot(sent.file).size == 1
    }
}

/** What reached the device in one try. */
internal data class Sent(
    val file: FileKind?,
    val picture: VideoCodecFamily?,
    val whatPlays: Boolean = false,
    val converted: Int? = null,
) {
    val hasAPicture: Boolean get() = file?.picture ?: (picture != null)
}

internal class PretendWays(private val media: Media, private val there: There) : Ways {
    var trouble: WhyItFailed? = null
    var card = Sending(to = Receiver(there.name))
        private set
    var whyConverted: Reason? = null
        private set
    private val versions = ArrayDeque(media.otherVersions)
    private var version: VideoCodecFamily? = media.family
    var inPieces: VideoCodecFamily? = null
        private set
    var convertedTo: Int? = null
        private set
    var cutUp: CastItem? = null
        private set

    override fun look(wanted: WantedThere, item: CastItem, anyway: Boolean): Look {
        val takesNone = wanted.takes.takesNone?.takeUnless { anyway && it == NoOriginal.NO_SCREEN }
        val kind = if (media.apart && item.listening) FileKind("audio/mp4") else media.kind
        val cutUp = if (media.cutUp || !media.onTheWeb) Takes.NOT_SAID else Takes.NO
        return when {
            takesNone != null -> Look.None(takesNone)
            media.apart && !item.listening -> Look.None(NoOriginal.COMES_APART)
            item.listening && kind.picture -> Look.None(NoOriginal.ONLY_THE_SOUND_OF_A_FILM)
            else -> whole(item, kind, cutUp, wanted.takes.takes(kind))
        }
    }

    private fun whole(item: CastItem, kind: FileKind, cutUp: Takes, taken: TakesFile): Look {
        val unless = (taken as? TakesFile.No)?.why
        if (unless != null && unless != NoOriginal.NOT_ON_ITS_LIST) return Look.None(unless, kind, cutUp)
        val type = (taken as? TakesFile.As)?.type ?: kind.type
        return Look.Whole(item, "http://pi", "/a/file", NoBytes, kind, cutUp, type, unless)
    }

    override fun give(look: Look.Whole, wanted: WantedThere): Original.Given {
        card = Sending(to = card.to)
        convertedTo = null
        return StandIn.given(look)
    }

    override fun converts(item: CastItem): Boolean =
        there.fromAPhone && media.hasPicture && media.otherVersions.isEmpty()

    override fun converted(item: CastItem, format: CastFormat, because: Reason, lower: Boolean): String? {
        if (lower && convertedTo != FULL_HD) return null
        card = Sending(to = card.to)
        whyConverted = because
        convertedTo = (if (lower) LOWEST else FULL_HD).takeIf { media.keepsUp }
        inPieces = VideoCodecFamily.AVC.takeIf { media.keepsUp }
        return "http://phone/c/0/${format.file}"
    }

    override fun pieces(item: CastItem, format: CastFormat, why: Reason?): String {
        card = Sending(to = card.to)
        cutUp = item
        convertedTo = null
        whyConverted = why
        val carried = version?.takeIf { format == CastFormat.DASH || format.cutsFilesOf(it) }
        inPieces = carried?.takeIf { media.hasPicture && media.cutUp && !item.listening && it in there.shows }
        return "http://pi/c/0/${format.file}"
    }

    override fun anotherVersion(mediaId: String): Boolean {
        version = versions.removeFirstOrNull() ?: return false
        return true
    }

    override fun trouble(item: CastItem, url: String): WhyItFailed? = trouble

    override fun <T> movingOn(mediaId: String, why: Why, open: () -> T): T = open()

    override fun tell(mediaId: String, facts: Sending.() -> Sending) {
        card = card.facts()
    }
}

private object StandIn {
    fun given(look: Look.Whole) = Original.Given(
        "http://pi/c/0/original",
        look.type,
        FileFacts(look.kind, look.file.bytes),
    )
}

private object NoBytes : WholeFile {
    override val bytes = 9L
    override val saidType: String? = null
    override fun read(span: ByteSpan) = ByteArray(0)
    override fun from(first: Long, length: Long): InputStream = ByteArray(0).inputStream()
}

/** How it ended: what plays now, or the words of the end, after everything that was tried. */
internal class Ended(val tries: List<Sent>, val plays: Sent?, val over: WhyItFailed?, val ways: PretendWays)

internal fun sendTo(
    there: There,
    media: Media,
    memory: SendingMemory = SendingMemory(),
    trouble: WhyItFailed? = null,
    before: Sending? = null,
): Ended {
    val ways = PretendWays(media, there).also { it.trouble = trouble }
    before?.let { ways.tell(media.name) { it } }
    val item = CastItem(
        media.name,
        "/a/file",
        separateAudioUrl = "/its/sound".takeIf { media.apart },
        listening = media.listening,
        ladder = (listOfNotNull(media.family) + media.otherVersions).filter { media.otherVersions.isNotEmpty() }
            .map { CastRung("https://pictures.example/${it.name}", 1080, it.name) },
        subtitles = media.captions,
        defaultSubtitleLanguage = media.captions.firstOrNull()?.language,
    )
    val shows = { _: String -> ways.inPieces != null }
    val walk = SendingWalk(WantedThere(item, there.name, there.format, there.takes, shows), ways, memory)
    val tries = mutableListOf<Sent>()
    var load: CastLoad? = walk.load(media.name, startAtMs = 7_000)
    var over: WhyItFailed? = null
    while (load != null && tries.size < MOST_TRIES) {
        check(load.startAtMs == 7_000L) { "the place was lost: ${load?.startAtMs}" }
        val file = load.file?.kind
        val sent = Sent(file, if (file == null) ways.inPieces else null, load.playWhatYouCan, ways.convertedTo)
        tries += sent
        if (there.plays(sent)) {
            load.ifItPlays?.invoke(file?.let(there.cannot).orEmpty())
            return Ended(tries, sent, null, ways)
        }
        when (val next = checkNotNull(load.ifRefused).invoke(7_000)) {
            is NextWay.Go -> load = next.what
            is NextWay.Over -> {
                over = next.why
                load = null
            }
        }
    }
    return Ended(tries, null, over, ways)
}

internal const val MOST_TRIES = 12
internal const val FULL_HD = 1080
internal const val LOWEST = 480

internal fun dlna(name: String, sink: String, shows: Set<VideoCodecFamily>, playsFile: (FileKind) -> Boolean): There {
    val listed = SinkList(sink)
    val takes = object : TakesFiles {
        override fun takes(file: FileKind) = listed.spellingOf(file.type)?.let { TakesFile.As(it) }
            ?: TakesFile.No(NoOriginal.NOT_ON_ITS_LIST)
        override fun hears(sound: String) = listed.hears(sound)
        override val saysItTakes = sink.ifBlank { null }
    }
    return There(name, CastFormat.HLS, takes, playsFile, shows)
}

/** Our own TV app: it reads DASH and files, and says of every sound whether it decodes it. */
internal fun totumTv(
    name: String,
    shows: Set<VideoCodecFamily>,
    sounds: Set<String>,
    listsTenBits: Boolean = false,
): There {
    fun shown(file: FileKind) = VideoCodecFamily.of(file.codec)?.let { it in shows } ?: true
    val cannot = { file: FileKind ->
        listOfNotNull(
            CannotPlay(CannotPlay.Part.PICTURE, CannotPlay.Why.NO_DECODER).takeUnless { shown(file) },
            CannotPlay(CannotPlay.Part.SOUND, CannotPlay.Why.NO_DECODER, file.sound)
                .takeUnless { file.sound == null || file.sound in sounds },
        )
    }
    val takes = object : TakesFiles {
        override fun takes(file: FileKind) =
            if (shown(file)) TakesFile.As(file.type) else TakesFile.No(NoOriginal.NOT_ON_ITS_LIST)
        override fun hears(sound: String) = if (sound in sounds) Takes.YES else Takes.NO
        override val saysItTakes = "$shows $sounds"
        override fun listsTheBitsOf(file: FileKind) = listsTenBits
        override val playsWhatItCan = true
    }
    return There(name, CastFormat.DASH, takes, { cannot(it).isEmpty() }, shows, cannot = cannot)
}

private val EVERYTHING = VideoCodecFamily.entries.toSet()
private val AVC = setOf(VideoCodecFamily.AVC)
private val AVC_HEVC = setOf(VideoCodecFamily.AVC, VideoCodecFamily.HEVC)

private fun sinkOf(vararg types: String) = types.joinToString(",") { "http-get:*:$it:*" }

private fun FileKind.isPlain(families: Set<VideoCodecFamily>, vararg types: String): Boolean =
    type in types && (!picture || VideoCodecFamily.of(codec) in families)

internal val EVERY_SOUND: List<String?> = listOf(
    null, Sounds.AAC, Sounds.MP3, Sounds.AC3, Sounds.E_AC3, Sounds.DTS, Sounds.DTS_HD, Sounds.TRUE_HD,
    Sounds.OPUS, Sounds.VORBIS, Sounds.FLAC, Sounds.ALAC,
)

/** One of every way there is to a device. */
internal val EVERY_KIND_OF_DEVICE: List<There> = listOf(
    dlna("DLNA, an old TV", sinkOf("video/mp4", "audio/mpeg", "audio/mp4"), AVC) {
        it.isPlain(AVC, "video/mp4", "audio/mpeg", "audio/mp4")
    },
    dlna(
        "DLNA, a newer TV that lists its sounds",
        sinkOf("video/mp4", "video/x-matroska", "video/webm", "audio/mpeg", "audio/mp4", "audio/vnd.dts", "audio/ac3"),
        AVC_HEVC,
    ) { it.isPlain(AVC_HEVC, "video/mp4", "video/x-matroska", "audio/mpeg", "audio/mp4") },
    dlna("DLNA, an app that lists nothing", "", AVC) { it.isPlain(AVC, "video/mp4", "audio/mpeg") },
    dlna("DLNA, one that lists a star and refuses much", sinkOf("*"), AVC) { it.isPlain(AVC, "video/mp4") },
    There("AirPlay", CastFormat.HLS, TakesFiles(AirPlayFiles::takes), { it.isPlain(AVC_HEVC, "video/mp4") }, AVC_HEVC),
    There("a speaker", CastFormat.HLS, Speaker, { !it.picture }, emptySet()),
    There("Kodi", CastFormat.HLS_FFMPEG, HearsEverything, { true }, EVERYTHING),
    There("a Chromecast on the Pi", CastFormat.DASH, OnlyPieces, { false }, EVERYTHING, fromAPhone = false),
    totumTv("Totum TV that decodes every sound", AVC_HEVC, EVERY_SOUND.filterNotNull().toSet()),
    totumTv("Totum TV that decodes few sounds", AVC, setOf(Sounds.AAC, Sounds.MP3, Sounds.OPUS)),
)

private object OnlyPieces : TakesFiles {
    override fun takes(file: FileKind) = TakesFile.As(file.type)
    override val takesNone = NoOriginal.THIS_WAY_CANNOT_CARRY_IT
}

private object Speaker : TakesFiles {
    override fun takes(file: FileKind) = TakesFile.As(file.type)
    override val takesNone = NoOriginal.NO_SCREEN
}

private object HearsEverything : TakesFiles {
    override fun takes(file: FileKind) = TakesFile.As(file.type)
    override fun hears(sound: String) = Takes.YES
}

private val EVERY_PICTURE = listOf("avc1", "hvc1", "hev1", "vp09", "av01")

/** Every wrapping with every picture and every sound, on disk and on the web, and what is no film. */
internal val EVERY_KIND_OF_MEDIA: List<Media> = buildList {
    listOf("video/mp4", "video/x-matroska", "video/webm").forEach { type ->
        EVERY_PICTURE.forEach { codec ->
            EVERY_SOUND.forEach { sound -> add(Media("$type $codec $sound", FileKind(type, codec, sound))) }
        }
    }
    listOf("video/mp4", "video/x-matroska").forEach { type ->
        EVERY_SOUND.forEach { add(Media("$type avc1 in ten bits $it", FileKind(type, "avc1", it, bits = 10))) }
    }
    listOf("video/x-msvideo", "video/x-ms-wmv", "video/mp2t", "video/mpeg", "video/x-flv").forEach { type ->
        EVERY_SOUND.forEach { sound ->
            val kind = FileKind(type, null, sound)
            add(Media("$type $sound on this phone", kind, cutUp = false))
            add(Media("$type $sound on the web", kind, cutUp = false, onTheWeb = true))
        }
    }
    listOf("audio/mpeg", "audio/mp4", "audio/flac", "audio/ogg", "audio/x-ms-wma", "audio/aiff").forEach {
        add(Media(it, FileKind(it)))
    }
    val versions = listOf(VideoCodecFamily.AVC, VideoCodecFamily.AVC)
    add(Media("a video in versions", FileKind("video/webm", "vp09"), apart = true, otherVersions = versions))
    add(Media("a video, only listened to", FileKind("video/webm", "vp09"), apart = true, listening = true))
    add(Media("a film, only listened to", FileKind("video/mp4", "avc1", Sounds.DTS), listening = true))
}

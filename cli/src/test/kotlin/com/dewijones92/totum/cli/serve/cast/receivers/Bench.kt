package com.dewijones92.totum.cli.serve.cast.receivers

import com.dewijones92.totum.cli.serve.cast.ChromecastPlayer
import com.dewijones92.totum.cli.serve.cast.PiStreams
import com.dewijones92.totum.cli.serve.cast.piMediaTools
import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.cli.serve.targets.PlayRequest
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.picture
import com.dewijones92.totum.domain.sending.Captions
import com.dewijones92.totum.domain.sending.Receiver as Said
import com.dewijones92.totum.playback.SoundSettings
import com.dewijones92.totum.playback.cast.CastItem
import com.dewijones92.totum.playback.cast.CastRung
import com.dewijones92.totum.playback.cast.CastSubtitleSource
import com.dewijones92.totum.playback.cast.SendingRecorder
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.OriginalFirst
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import javax.imageio.ImageIO
import kotlin.math.abs

internal class Bench(private val receiver: Receiver, private val media: File, private val out: File) {
    private val host = wanted("TOTUM_RECEIVER_SEES_US_AT")
    private val streams =
        PiStreams(ProcessedSound(), "http://$host:$STREAMS", STREAMS, tools = piMediaTools(File(out, "work")))
    private val sent = NotesTheWay(receiver.control())
    private val control = OriginalFirst(receiver.name, sent)
    private val player = ChromecastPlayer(receiver.name, control, streams)
    private val ended = CopyOnWriteArrayList<Boolean>()

    @Volatile
    private var toldOfCaptions: Captions? = null

    private var loads = 0
    private var title = ""

    init {
        player.tellsWhatItSendsTo(
            SendingRecorder(Said(receiver.name)) { all ->
                toldOfCaptions = all.lastOrNull { it.itemId != null }?.captions
            },
        )
        control.onEnded = { ended += it }
        check(runBlocking { control.reachable() }) { "${receiver.name} does not answer: ${control.whyUnreachable}" }
        FileWeb(media).start()
    }

    fun tried(kind: Kind, step: Step): String? = runCatching {
        when (step) {
            Step.START -> from(kind, 0, 1_000L..ARRIVES_MS)
            Step.KEPT_PLACE -> from(kind, KEPT_MS, KEPT_MS..KEPT_MS + ARRIVES_MS)
            Step.SEEK -> {
                player.seek(SOUGHT_MS)
                Thread.sleep(SETTLES_MS)
                arrives(kind, SOUGHT_MS..SOUGHT_MS + ARRIVES_MS, step)
            }
            Step.PAUSE -> pausedAndOn(kind)
            Step.NEXT -> {
                load(request(if (kind.shows == Shows.SONG) "song" else "film", short(kind), 0))
                arrives(kind, 1_000L..ARRIVES_MS, step)
            }
            Step.END -> endsOnce()
            Step.QUEUE -> TwoInAQueue(player, host, File(media, short(kind)), ++loads).use { queue ->
                ended.clear()
                title = queue.second
                queue.goesOnByItself(LIMIT_MS * 2) ?: arrives(kind, 1_000L..ARRIVES_MS, step)
            }
            Step.SOUND_FIRST -> soundThenPicture(kind)
        }
    }.getOrElse { "failed: $it" }

    /** What the receiver was given last, so that a row that works also says whether it was the original. */
    fun wayThatPlays(): String {
        val load = sent.last ?: return "nothing"
        val way = load.file?.let { "the original, ${it.kind}" } ?: "pieces, ${load.contentType}"
        return way + toldOfCaptions?.let { ", with $it" }.orEmpty()
    }

    fun stop() {
        player.stop()
        Thread.sleep(SETTLES_MS)
    }

    private fun soundThenPicture(kind: Kind): String? {
        val soundPlaysMs = if (kind == Kind.SAVED_FILM) 0L else SOUND_PLAYS_MS
        val film = requestFor(kind, KEPT_MS + soundPlaysMs)
        load(request("song", "song.m4a", KEPT_MS).copy(title = film.title), captions = kind == Kind.FILM_WITH_CAPTIONS)
        Thread.sleep(soundPlaysMs)
        player.play(film)
        val wrong = arrives(kind, film.startAtMs..film.startAtMs + ARRIVES_MS, Step.SOUND_FIRST)
        return wrong ?: if (ended.isEmpty()) null else "it was called ended while its picture came: $ended"
    }

    private fun from(kind: Kind, startAtMs: Long, place: LongRange): String? {
        if (kind == Kind.PHOTO && !control.showsStills) return "it is not offered one"
        load(requestFor(kind, startAtMs), captions = kind == Kind.FILM_WITH_CAPTIONS)
        val step = if (startAtMs == 0L) Step.START else Step.KEPT_PLACE
        return arrives(kind, if (kind == Kind.LIVE) 0L..Long.MAX_VALUE else place, step)
    }

    private fun load(request: PlayRequest, captions: Boolean = false) {
        ended.clear()
        player.showCaptions(LANGUAGE.takeIf { captions })
        title = request.title
        player.play(request)
    }

    private fun requestFor(kind: Kind, at: Long): PlayRequest = when (kind) {
        Kind.SONG -> request("song", "song.m4a", at)
        Kind.SAVED_FILM -> request("saved", "video.mp4", at)
        Kind.FILM_WITH_CAPTIONS -> request("captions", "video.mp4", at).copy(cast = withCaptions())
        Kind.KARAOKE -> request("karaoke", "", at).copy(url = web("video.mp4"))
        Kind.PHONE_VIDEO -> request("camera", "camera.mp4", at)
        Kind.UPRIGHT_VIDEO -> request("upright", "upright.mp4", at)
        Kind.FILM_IN_PIECES -> request("pieces", "pieces.mp4", at)
        Kind.PIECES_WITH_NO_INDEX -> request("no index", "noindex.mp4", at)
        Kind.YOUTUBE -> request("youtube", "", at).copy(url = web("$PLAYS_YOUTUBE/picture.mp4"), cast = asYouTube())
        Kind.YOUTUBE_SOUND -> requestFor(Kind.YOUTUBE, at).copy(
            picture = false,
            cast = asYouTube().copy(listening = true),
        )
        Kind.SONG_WITH_A_VIDEO -> requestFor(Kind.YOUTUBE, at).copy(
            picture = aSongWithAVideo.picture != Picture.NO,
            cast = asYouTube().copy(listening = aSongWithAVideo.picture == Picture.NO),
        )
        Kind.LIVE -> request("live", "", at).copy(url = web("live/live.m3u8"))
        Kind.PODCAST -> request("podcast", "", at).copy(url = web("podcast.mp3"), picture = false)
        Kind.PHOTO -> request("photo", "", at).copy(url = web("photo.jpg"), still = true)
    }

    private fun web(path: String) = "http://$host:${FileWeb.PORT}/$path"

    private fun request(name: String, file: String, at: Long) = PlayRequest(
        File(media, file).path,
        host,
        SoundSettings(),
        at,
        picture = true,
        title = "$name ${++loads}",
    )

    private fun withCaptions() = CastItem(
        "captions",
        File(media, "video.mp4").path,
        subtitles = listOf(CastSubtitleSource(File(media, "words.vtt").path, LANGUAGE, "English")),
        durationMs = 120_000,
    )

    private fun asYouTube() = CastItem(
        "youtube",
        web("$PLAYS_YOUTUBE/picture.mp4"),
        separateAudioUrl = web("$PLAYS_YOUTUBE/sound.m4a"),
        ladder = listOf(CastRung(web("$PLAYS_YOUTUBE/picture.mp4"), 720, "avc1.64001f")),
        durationMs = 120_000,
    )

    private val aSongWithAVideo = PlayableItem(
        MediaItem(
            id = MediaItemId("song-with-a-video"),
            sourceId = SourceId("bench"),
            title = "a song that has a video",
            publishedAt = null,
            duration = null,
            mediaUrl = null,
            contentKind = MediaContentKind.MUSIC,
        ),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=bench")),
    )

    private fun place(seen: Seen): Long? = if (seen.shows == Shows.NOTHING) {
        null
    } else {
        seen.positionMs ?: control.reading()?.takeIf { it.playing }?.positionMs
    }

    private fun arrives(kind: Kind, place: LongRange, step: Step): String? {
        val from = System.currentTimeMillis()
        var seen = receiver.seen()
        while (seen.shows != kind.shows || (seen.title ?: title) != title || (place(seen) ?: -1) !in place) {
            if (System.currentTimeMillis() - from > LIMIT_MS) {
                val told = control.reading()?.positionMs
                return "wanted ${kind.shows} \"$title\" at $place, got $seen, control ${told}ms"
            }
            Thread.sleep(LOOK_MS)
            seen = receiver.seen()
        }
        val at = checkNotNull(place(seen))
        val shot = File(out, "${kind.name}-${step.name}.png".lowercase())
        receiver.screenshot(shot)
        Thread.sleep(MOVES_MS)
        val stands = wrongWithTheMove(at, place(receiver.seen()), MOVES_MS)
        return when {
            stands != null -> stands
            kind == Kind.UPRIGHT_VIDEO -> noPicture(shot, TOP_OF_AN_UPRIGHT_ONE, BOTTOM_OF_AN_UPRIGHT_ONE)
            kind.shows == Shows.FILM -> noPicture(shot, LEFT_HALF, RIGHT_HALF)
                ?: if (kind == Kind.FILM_WITH_CAPTIONS) noWords(shot) else null
            ended.isNotEmpty() -> "it was called ended while it played"
            else -> null
        }
    }

    private fun noPicture(first: File, green: Part, moves: Part): String? {
        val from = System.currentTimeMillis()
        while (Shot(first).greenIn(green) < GREEN_SHARE && System.currentTimeMillis() - from < COMES_UP_MS) {
            Thread.sleep(LOOK_MS)
            receiver.screenshot(first)
        }
        Thread.sleep(MOVES_MS / 2)
        val second = File(first.path.replace(".png", "-later.png")).also(receiver::screenshot)
        val before = Shot(first)
        val isGreen = before.greenIn(green)
        val changed = before.changedIn(moves, Shot(second))
        return when {
            isGreen < GREEN_SHARE -> "the film is not as it should be: ${(isGreen * PERCENT).toInt()}% green in $green"
            changed < CHANGED_SHARE -> "the picture stands still"
            else -> null
        }
    }

    /** They come and go every four seconds, so what a player writes over a film by itself does not count. */
    private fun noWords(shot: File): String? {
        val looked = File(shot.path.replace(".png", "-words.png"))
        val from = System.currentTimeMillis()
        val turns = mutableListOf<Boolean>()
        while (turns.size <= WORDS_COME_AND_GO) {
            if (System.currentTimeMillis() - from > LIMIT_MS * 2) {
                return "the words did not come and go on the screen (there: $turns); given were $toldOfCaptions"
            }
            receiver.screenshot(shot)
            val areThere = Shot(shot).whiteIn(WHERE_WORDS_ARE) > WORDS_SHARE
            if (areThere) shot.copyTo(looked, overwrite = true)
            if (areThere != turns.lastOrNull()) turns += areThere
        }
        return null
    }

    private fun pausedAndOn(kind: Kind): String? {
        player.pause(true)
        val told = List(LOOKS_AT_A_PAUSE) {
            Thread.sleep(PAUSED_MS)
            control.reading()
        }
        val places = told.map { it?.positionMs ?: 0 }
        val isStill = places.max() - places.min() <= A_WHOLE_SECOND_MS
        if (!isStill || told.any { it?.paused != true }) {
            return "not paused: ${told.map { it?.positionMs }} ms, paused=${told.map { it?.paused }}"
        }
        player.pause(false)
        Thread.sleep(SETTLES_MS)
        return arrives(kind, places.min()..places.max() + ARRIVES_MS, Step.PAUSE)
    }

    private fun endsOnce(): String? {
        val from = System.currentTimeMillis()
        while (ended.isEmpty() && System.currentTimeMillis() - from < LIMIT_MS) Thread.sleep(LOOK_MS)
        Thread.sleep(PAUSED_MS)
        return if (ended.toList() == listOf(false)) null else "ends heard, failed or not: $ended"
    }

    private companion object {
        const val STREAMS = 8099
        const val PLAYS_YOUTUBE = "googlevideo.com"
        const val KEPT_MS = 25_000L
        const val SOUGHT_MS = 65_000L
        const val SOUND_PLAYS_MS = 2_000L
        const val ARRIVES_MS = 9_000L
        const val SETTLES_MS = 1_500L
        const val MOVES_MS = 4_000L
        const val PAUSED_MS = 3_000L
        const val LOOKS_AT_A_PAUSE = 3
        const val A_WHOLE_SECOND_MS = 1_000L
        const val LIMIT_MS = 20_000L
        const val COMES_UP_MS = 10_000L
        const val LOOK_MS = 250L
        const val GREEN_SHARE = 0.6
        const val CHANGED_SHARE = 0.02
        const val PERCENT = 100
        const val LANGUAGE = "en"
        const val WORDS_COME_AND_GO = 3
        const val WORDS_SHARE = 0.005
    }
}

private class NotesTheWay(private val device: CastControl) : CastControl by device {
    @Volatile
    var last: CastLoad? = null
        private set

    override fun load(what: CastLoad) {
        last = what
        device.load(what)
    }
}

private fun short(kind: Kind) = if (kind.shows == Shows.SONG) "short.m4a" else "short.mp4"

private data class Part(val left: Double, val right: Double, val top: Double, val bottom: Double)

private val LEFT_HALF = Part(left = 0.0, right = 0.5, top = 0.0, bottom = 1.0)
private val RIGHT_HALF = Part(left = 0.5, right = 1.0, top = 0.0, bottom = 1.0)
private val WHERE_WORDS_ARE = Part(left = 0.1, right = 0.48, top = 0.6, bottom = 1.0)
private val TOP_OF_AN_UPRIGHT_ONE = Part(left = 0.42, right = 0.58, top = 0.0, bottom = 0.5)
private val BOTTOM_OF_AN_UPRIGHT_ONE = Part(left = 0.42, right = 0.58, top = 0.5, bottom = 1.0)

private class Shot(file: File) {
    private val image = checkNotNull(ImageIO.read(file)) { "$file is not a picture" }

    private fun share(part: Part, test: (x: Int, y: Int) -> Boolean): Double {
        val across = (image.width * part.left).toInt() until (image.width * part.right).toInt() step EVERY
        val down = (image.height * part.top).toInt() until (image.height * part.bottom).toInt() step EVERY
        val spots = across.flatMap { x -> down.map { y -> x to y } }
        return spots.count { (x, y) -> test(x, y) }.toDouble() / spots.size
    }

    private fun colours(x: Int, y: Int) = java.awt.Color(image.getRGB(x, y)).let { listOf(it.red, it.green, it.blue) }

    fun greenIn(part: Part): Double = share(part) { x, y ->
        val (red, green, blue) = colours(x, y)
        green > BRIGHT && red < DARK && blue < DARK
    }

    /** Or yellow, as some players write them. */
    fun whiteIn(part: Part): Double = share(part) { x, y ->
        val (red, green, _) = colours(x, y)
        red > WHITE && green > WHITE
    }

    fun changedIn(part: Part, later: Shot): Double = share(part) { x, y ->
        colours(x, y).zip(later.colours(x, y)).any { (before, after) -> abs(before - after) > DIFFERENT }
    }

    private companion object {
        const val EVERY = 4
        const val BRIGHT = 90
        const val DARK = 80
        const val WHITE = 190
        const val DIFFERENT = 40
    }
}

private class FileWeb(private val folder: File) {
    private val server = HttpServer.create(InetSocketAddress(PORT), 0)

    fun start() {
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/") { exchange -> runCatching { answer(exchange) }.also { exchange.close() } }
        server.start()
    }

    private fun answer(exchange: HttpExchange) {
        Thread.sleep(FAR_AWAY_MS)
        val file = File(folder, exchange.requestURI.path.trimStart('/').removePrefix("googlevideo.com/"))
        if (!file.isFile) return exchange.sendResponseHeaders(NOT_FOUND, -1)
        val range = exchange.requestHeaders.getFirst("Range")?.removePrefix("bytes=")?.split('-')
        RandomAccessFile(file, "r").use { source ->
            val first = range?.first()?.toLongOrNull() ?: 0
            val last = minOf(range?.getOrNull(1)?.toLongOrNull() ?: Long.MAX_VALUE, source.length() - 1)
            val length = last - first + 1
            if (range != null) exchange.responseHeaders.add("Content-Range", "bytes $first-$last/${source.length()}")
            exchange.responseHeaders.add("Accept-Ranges", "bytes")
            exchange.responseHeaders.add("Content-Type", TYPES[file.extension] ?: "application/octet-stream")
            val status = if (range == null) OK else PARTIAL
            if (exchange.requestMethod == "HEAD") {
                exchange.responseHeaders.add("Content-Length", "$length")
                return exchange.sendResponseHeaders(status, -1)
            }
            exchange.sendResponseHeaders(status, length)
            source.seek(first)
            val buffer = ByteArray(BUFFER)
            var left = length
            while (left > 0) {
                val read = source.read(buffer, 0, minOf(left, BUFFER.toLong()).toInt())
                if (read < 0) return
                exchange.responseBody.write(buffer, 0, read)
                left -= read
            }
        }
    }

    companion object {
        const val PORT = 8097
        private const val FAR_AWAY_MS = 100L
        private const val BUFFER = 65_536
        private const val OK = 200
        private const val PARTIAL = 206
        private const val NOT_FOUND = 404
        private val TYPES = mapOf(
            "m3u8" to "application/vnd.apple.mpegurl",
            "ts" to "video/mp2t",
            "m4a" to "audio/mp4",
            "mp3" to "audio/mpeg",
            "mp4" to "video/mp4",
            "jpg" to "image/jpeg",
        )
    }
}

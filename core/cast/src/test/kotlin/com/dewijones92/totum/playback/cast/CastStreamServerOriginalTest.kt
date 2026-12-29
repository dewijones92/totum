package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.DlnaFile
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.NextWay
import com.dewijones92.totum.playback.cast.control.NoOriginal
import com.dewijones92.totum.playback.cast.control.Sounds
import com.dewijones92.totum.playback.cast.control.Takes
import com.dewijones92.totum.playback.cast.control.TakesFile
import com.dewijones92.totum.playback.cast.control.TakesFiles
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

class CastStreamServerOriginalTest {

    private val port = TestPorts.free()
    private val host = FakeCastHost("http://pi:$port")
    private val dir = Files.createTempDirectory("cast-original").toFile()
    private val sources = mutableListOf<CastHttpServer>()
    private val laterOn = mutableListOf<() -> Unit>()
    private val server = CastStreamServer(
        engines = { FakeAudioEngine() },
        skipSilence = { true },
        host = host,
        tvs = FakeCastTv(),
        tools = null,
        port = port,
        later = { _, work -> laterOn += work },
    )

    @After
    fun tidy() {
        server.stopAll()
        sources.forEach { it.stop() }
    }

    private fun resource(name: String): File = File(dir, name).also {
        it.writeBytes(checkNotNull(javaClass.getResourceAsStream("/cast/$name")).use { stream -> stream.readBytes() })
    }

    private fun here(url: String) = url.replace("http://pi:$port", "http://127.0.0.1:$port")

    private fun get(url: String, range: String? = null) = fetchFrom(here(url), range)

    private fun asked(url: String, method: String, vararg headers: Pair<String, String>): HttpURLConnection =
        (URL(here(url)).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            headers.forEach { (name, value) -> setRequestProperty(name, value) }
        }

    private fun original(
        item: CastItem,
        owner: String = "TV",
        takes: TakesFiles = TakesFiles { TakesFile.As(it.type) },
    ) = server.originalFor(item, owner, takes)

    private fun given(item: CastItem, owner: String = "TV"): Original.Given = original(item, owner) as Original.Given

    private fun loaded(item: CastItem): CastLoad {
        val wanted = WantedThere(item, "TV", CastFormat.HLS, TakesFiles { TakesFile.As(it.type) })
        return checkNotNull(server.walk(wanted).load("Film", startAtMs = 5_000))
    }

    private fun CastLoad.refused(): NextWay = checkNotNull(ifRefused).invoke(7_000)

    private fun whyNot(item: CastItem): NoOriginal = (original(item) as Original.None).why

    private val askedOfTheSource = CopyOnWriteArrayList<String?>()

    private fun source(name: String = "item/7/stream?api_key=secret", answer: (HttpRequest) -> HttpReply): String {
        val one = CastHttpServer(
            {
                askedOfTheSource += it.header("range")
                answer(it)
            },
            InetAddress.getLoopbackAddress(),
        )
        sources += one
        return "http://127.0.0.1:${one.start(0)}/$name"
    }

    private fun whole(file: File, type: String): (HttpRequest) -> HttpReply =
        { LocalRanges.reply(file, it.header("range"), type) }

    @Test
    fun `a film is known by its sound, whichever container it lies in`() {
        fun with(name: String, sound: String, instead: String): FileKind {
            val bytes = String(resource(name).readBytes(), Charsets.ISO_8859_1).replace(sound, instead)
            val film = File(dir, "$instead-$name").apply { writeBytes(bytes.toByteArray(Charsets.ISO_8859_1)) }
            return given(CastItem(film.name, film.path)).file.kind
        }

        assertEquals(Sounds.DTS, with("hevc-audio-first.mkv", "A_AAC", "A_DTS").sound)
        assertEquals(Sounds.AC3, with("hevc-audio-first.mkv", "A_AAC", "A_AC3").sound)
        assertEquals(Sounds.DTS, with("avc-bframes-moov-end.mp4", "mp4a", "dtsc").sound)
        assertEquals(Sounds.E_AC3, with("avc-bframes-moov-end.mp4", "mp4a", "ec-3").sound)
    }

    @Test
    fun `every kind of file is given whole and in parts, as what it is`() {
        listOf(
            "avc-bframes-moov-end.mp4" to FileKind("video/mp4", "avc1", Sounds.AAC),
            "hvc1-whole-320x180.mp4" to FileKind("video/mp4", "hvc1"),
            "hevc-audio-first.mkv" to FileKind("video/x-matroska", "hev1", Sounds.AAC),
            "vp9-320x180.webm" to FileKind("video/webm", "vp09"),
            "picture.avi" to FileKind("video/x-msvideo"),
            "picture.wmv" to FileKind("video/x-ms-wmv"),
            "song.mp3" to FileKind("audio/mpeg"),
            "song.wma" to FileKind("audio/x-ms-wma"),
        ).forEach { (name, kind) ->
            val file = resource(name)

            val given = given(CastItem(name, file.path, durationMs = 9_000))

            assertEquals(name, kind, given.file.kind)
            assertEquals(name, kind.type, given.type)
            assertEquals(name, file.length() to 9_000L, given.file.bytes to given.file.durationMs)
            assertTrue(given.url, given.url.endsWith("/original.${file.extension}"))
            assertTrue(name, get(given.url).second.contentEquals(file.readBytes()))
            val part = get(given.url, "bytes=100-299")
            assertEquals(name, 206, part.first)
            assertTrue(name, part.second.contentEquals(file.readBytes().copyOfRange(100, 300)))
        }
    }

    @Test
    fun `any part can be asked for, on disk and over the web alike`() {
        val film = resource("avc-bframes-moov-end.mp4")
        val bytes = film.readBytes()
        val size = bytes.size
        listOf(film.path, source(answer = whole(film, "video/mp4"))).forEach { address ->
            val url = given(CastItem(address, address)).url

            val lastNine = bytes.copyOfRange(size - 9, size)
            assertTrue("open-ended", get(url, "bytes=${size - 9}-").second.contentEquals(lastNine))
            assertTrue("the last ones", get(url, "bytes=-9").second.contentEquals(lastNine))
            assertEquals("past the end", 416, get(url, "bytes=$size-").first)
            assertEquals("bytes */$size", asked(url, "GET", "Range" to "bytes=$size-").getHeaderField("Content-Range"))
            val head = asked(url, "HEAD")
            assertEquals(200 to "$size", head.responseCode to head.getHeaderField("Content-Length"))
            assertEquals("bytes", head.getHeaderField("Accept-Ranges"))
        }
    }

    @Test
    fun `two connections at once each get their own part`() {
        val film = resource("avc-bframes-moov-end.mp4")
        val url = given(CastItem("film", source(answer = whole(film, "video/mp4")))).url

        val first = asked(url, "GET", "Range" to "bytes=0-").inputStream
        val start = ByteArray(10).also { first.read(it) }
        val second = get(url, "bytes=50-59").second
        val rest = first.readBytes()

        assertTrue(second.contentEquals(film.readBytes().copyOfRange(50, 60)))
        assertTrue((start + rest).contentEquals(film.readBytes()))
    }

    @Test
    fun `a jump asks the source for that part only, and its address and key are not in ours`() {
        val film = resource("avc-bframes-moov-faststart.mp4")
        val given = given(CastItem("7", source(answer = whole(film, "video/mp4")), durationMs = 9_000))
        askedOfTheSource.clear()

        val part = get(given.url, "bytes=700-799")

        assertTrue(part.second.contentEquals(film.readBytes().copyOfRange(700, 800)))
        assertEquals(listOf<String?>("bytes=700-799"), askedOfTheSource.toList())
        assertFalse(given.url, "secret" in given.url || "api_key" in given.url || "item/7" in given.url)
        assertEquals("video/mp4", given.type)
    }

    @Test
    fun `a DLNA question about the file is answered`() {
        val url = given(CastItem("song", resource("song.mp3").path)).url

        val answered = asked(url, "HEAD", "getcontentFeatures.dlna.org" to "1", "transferMode.dlna.org" to "Background")

        assertEquals(DlnaFile.FEATURES, answered.getHeaderField("contentFeatures.dlna.org"))
        assertEquals("Background", answered.getHeaderField("transferMode.dlna.org"))
        assertNull("not asked", asked(url, "HEAD").getHeaderField("contentFeatures.dlna.org"))
        assertEquals("Streaming", asked(url, "HEAD").getHeaderField("transferMode.dlna.org"))
    }

    @Test
    fun `a source that goes away halfway ends the answer short, and works again when it is back`() {
        val song = resource("song.mp3")
        var gone = false
        val url = source { request ->
            val whole = whole(song, "audio/mpeg")(request) as HttpReply.Stream
            val short = HttpReply.Stream(whole.status, whole.type, whole.length, whole.extra) { EndsAfter(50) }
            if (gone) short else whole
        }
        val given = loaded(CastItem("song", url))

        gone = true
        val connection = asked(given.url, "GET", "Range" to "bytes=0-")
        val got = runCatching { connection.inputStream.readBytes() }.getOrDefault(ByteArray(0))
        assertEquals("the whole length was promised", song.length(), connection.contentLengthLong)
        assertTrue("${got.size} bytes came", got.size <= 50)

        gone = false
        val rest = song.readBytes().copyOfRange(50, song.length().toInt())
        assertTrue(get(given.url, "bytes=50-").second.contentEquals(rest))
        assertTrue("it is the device that would not", given.refused() is NextWay.Go)
    }

    @Test
    fun `an original whose source broke was not refused by the device`() {
        val song = resource("song.mp3")
        var gone = false
        val away = HttpReply.Bytes(503, "text/plain", ByteArray(0))
        val url = source { if (gone) away else whole(song, "audio/mpeg")(it) }
        val given = loaded(CastItem("song", url))
        gone = true

        val answer = get(given.url, "bytes=0-")

        assertEquals(502, answer.first)
        val over = given.refused() as NextWay.Over
        assertEquals("nothing is held against the device", Reason.SOURCE_NOT_REACHED, over.why.reason)
        assertEquals("and its address is gone", 404, get(given.url).first)
    }

    @Test
    fun `an address that ran out is told apart from a source that is away`() {
        val song = resource("song.mp3")
        listOf(403, 410).forEach { status ->
            var old = false
            val no = HttpReply.Bytes(status, "text/plain", ByteArray(0))
            val given = loaded(CastItem("song", source { if (old) no else whole(song, "audio/mpeg")(it) }))
            old = true
            get(given.url, "bytes=0-")

            assertEquals("on the way", Reason.ADDRESS_RAN_OUT, given.sourceTrouble?.invoke()?.reason)
            assertEquals("$status", Reason.ADDRESS_RAN_OUT, (given.refused() as NextWay.Over).why.reason)
        }
    }

    @Test
    fun `an original is loaded with what it is, and when it is refused its address goes and the other way starts`() {
        val film = resource("hvc1-whole-320x180.mp4")

        val load = loaded(CastItem("film", film.path, durationMs = 9_000))
        val given = get(load.url).first
        val instead = (load.refused() as NextWay.Go).what

        assertTrue(load.url, load.url.endsWith("/original.mp4"))
        assertEquals(listOf("video/mp4", "Film"), listOf(load.contentType, load.title))
        assertEquals(5_000L to true, load.startAtMs to load.picture)
        assertEquals(FileKind("video/mp4", "hvc1") to film.length(), load.file?.let { it.kind to it.bytes })
        assertTrue(instead.url, instead.url.endsWith("/hls.m3u8"))
        assertEquals(7_000L, instead.startAtMs)
        assertEquals(200 to 404, given to get(load.url).first)
    }

    @Test
    fun `what has no known length, no parts, or lives somewhere else has no original, and no address is given`() {
        val song = resource("song.mp3")
        val radio = source { HttpReply.Stream(200, "audio/mpeg", null, emptyMap()) { song.inputStream() } }
        val noParts = source { HttpReply.Bytes(200, "audio/mpeg", song.readBytes()) }
        val gone = source { HttpReply.Bytes(404, "text/plain", ByteArray(0)) }
        val moved = mapOf("Location" to "https://127.0.0.1:1/x")
        val elsewhere = source { HttpReply.Bytes(302, "text/plain", ByteArray(0), moved) }

        listOf(radio, noParts, gone, elsewhere).forEach {
            assertEquals(it, NoOriginal.NOT_IN_PARTS, whyNot(CastItem(it, it)))
        }
        assertEquals(NoOriginal.NOT_IN_PARTS, whyNot(CastItem("none", File(dir, "none.mp4").path)))
    }

    @Test
    fun `sound alone is the sound's own file, and never the film it belongs to`() {
        val film = resource("avc-bframes-moov-end.mp4")
        val song = resource("song.mp3")

        val sound = given(CastItem("apart", film.path, separateAudioUrl = song.path, listening = true))

        assertEquals(FileKind("audio/mpeg"), sound.file.kind)
        assertTrue(get(sound.url).second.contentEquals(song.readBytes()))
        assertEquals(NoOriginal.ONLY_THE_SOUND_OF_A_FILM, whyNot(CastItem("film", film.path, listening = true)))
        assertEquals(NoOriginal.COMES_APART, whyNot(CastItem("both", film.path, separateAudioUrl = song.path)))
    }

    @Test
    fun `sound in pieces with an index, as YouTube gives it, is sound and not a film`() {
        val sound = File(dir, "sound.m4a").apply { writeBytes(soundInPieces()) }
        val film = resource("avc-fragmented-sidx.mp4")

        val given = given(CastItem("apart", film.path, separateAudioUrl = sound.path, listening = true))

        assertEquals(FileKind("audio/mp4"), given.file.kind)
        assertTrue(get(given.url).second.contentEquals(sound.readBytes()))
        assertEquals(NoOriginal.ONLY_THE_SOUND_OF_A_FILM, whyNot(CastItem("film", film.path, listening = true)))
    }

    @Test
    fun `a film in pieces is given as it is, with an index and without one`() {
        val film = resource("avc-fragmented-sidx.mp4")
        val withNoIndex = File(dir, "no-index.mp4").apply {
            val bytes = film.readBytes()
            val index = Mp4Layout.boxes(bytes, 0, bytes.size).first { it.type == "sidx" }
            writeBytes(bytes.copyOf(index.start) + bytes.copyOfRange(index.end, bytes.size))
        }

        listOf(film, withNoIndex, resource("hvc1-320x180.mp4")).forEach { file ->
            val given = given(CastItem(file.name, file.path))

            assertEquals(file.name, "video/mp4", given.file.kind.type)
            assertTrue(file.name, get(given.url).second.contentEquals(file.readBytes()))
        }
    }

    @Test
    fun `a film in pieces whose sound comes first is told by its picture`() {
        val film = withItsSoundFirst(resource("avc-fragmented-sidx.mp4").readBytes(), soundInPieces())
        val file = File(dir, "sound-first.mp4").apply { writeBytes(film) }

        assertEquals(FileKind("video/mp4", sound = Sounds.AAC), given(CastItem("film", file.path)).file.kind)
    }

    @Test
    fun `a live list has no original, and away from Wi-Fi nothing has`() {
        assertEquals(NoOriginal.A_LIST, whyNot(CastItem("live", "https://radio.example/live.m3u8")))
        assertEquals(NoOriginal.A_LIST, whyNot(CastItem("dash", "https://radio.example/live.mpd")))
        host.base = null
        assertEquals(NoOriginal.NO_PLACE_TO_FETCH_IT, whyNot(CastItem("song", resource("song.mp3").path)))
    }

    @Test
    fun `the device says under which name it takes the file, and what it does not take is not given`() {
        val song = CastItem("song", resource("song.mp3").path)

        val named = original(song, takes = TakesFiles { TakesFile.As("audio/mp3") }) as Original.Given
        val refused = original(song, takes = TakesFiles { TakesFile.No(NoOriginal.NOT_ON_ITS_LIST) }) as Original.None

        assertEquals("audio/mp3", named.type)
        assertEquals("audio/mp3", asked(named.url, "HEAD").contentType)
        assertEquals(NoOriginal.NOT_ON_ITS_LIST, refused.why)
    }

    @Test
    fun `a device with no screen has no original, and nothing is fetched to find that out`() {
        val song = CastItem("song", source(answer = whole(resource("song.mp3"), "audio/mpeg")), listening = true)
        val speaker = object : TakesFiles {
            override fun takes(file: FileKind) = TakesFile.As(file.type)
            override val takesNone = NoOriginal.NO_SCREEN
        }

        assertEquals(NoOriginal.NO_SCREEN, (original(song, takes = speaker) as Original.None).why)
        assertTrue(askedOfTheSource.isEmpty())
        assertEquals("audio/mpeg", given(song).type)
    }

    @Test
    fun `an address is good for one item on one device`() {
        val song = CastItem("song", resource("song.mp3").path)
        val film = CastItem("film", resource("avc-bframes-moov-end.mp4").path)
        val first = given(song)
        val elsewhere = given(song.copy(mediaId = "kitchen"), owner = "Kitchen")

        val second = given(film)
        assertEquals("until the device has let the first one go", 200, get(first.url).first)
        laterOn.toList().forEach { it() }

        assertEquals(404, get(first.url).first)
        assertEquals(200, get(second.url).first)
        assertEquals(200, get(elsewhere.url).first)
        server.release("film")
        assertEquals(404, get(second.url).first)
        server.stopAll()
        assertTrue(runCatching { get(elsewhere.url).first }.getOrDefault(404) == 404)
    }

    @Test
    fun `the TV's clock is the file's own, also after a cast that cut the silences`() {
        val song = CastItem("song", resource("song.mp3").path, listening = true)
        server.urlFor(song)
        assertNotNull(server.timelineFor("song"))

        given(song)

        assertNull(server.timelineFor("song"))
    }

    private class EndsAfter(private var left: Int) : InputStream() {
        override fun read(): Int = if (left-- > 0) 7 else -1
    }

    private class ReadsBeside(private val reads: Takes) : TakesFiles {
        override fun takes(file: FileKind) = TakesFile.As(file.type)
        override val readsSubtitlesBeside get() = reads
    }

    private fun withSubtitles(on: String?): CastItem {
        val srt = File(dir, "film.cy.vtt").apply { writeText("WEBVTT\n\n00:01.000 --> 00:02.500\n<v Boat>Helo\n") }
        return CastItem(
            "a",
            resource("avc-bframes-moov-faststart.mp4").path,
            subtitles = listOf(CastSubtitleSource(srt.path, "cy", "Cymraeg")),
            defaultSubtitleLanguage = on,
        )
    }

    private fun sentTo(reads: Takes, item: CastItem): CastLoad =
        checkNotNull(server.walk(WantedThere(item, "TV", CastFormat.HLS, ReadsBeside(reads))).load("Film", 0))

    @Test
    fun `with subtitles on, the original comes with them beside it, as SubRip`() {
        val load = sentTo(Takes.YES, withSubtitles(on = "cy"))

        val beside = checkNotNull(load.subtitles)
        assertEquals("1\n00:00:01,000 --> 00:00:02,500\nHelo\n", String(get(beside.url).second))
        assertEquals(beside.url, asked(load.url, "HEAD", "getCaptionInfo.sec" to "1").getHeaderField("CaptionInfo.sec"))
        assertNull(asked(load.url, "HEAD").getHeaderField("CaptionInfo.sec"))
        assertEquals(0, server.captionsOf("a")?.shown)
    }

    @Test
    fun `with subtitles off the TV is told of none, and it is known that it can be sent again with them`() {
        val load = sentTo(Takes.YES, withSubtitles(on = null))

        assertNotNull(load.file)
        assertNull(load.subtitles)
        val captions = checkNotNull(server.captionsOf("a"))
        assertNull(captions.shown)
        assertEquals(0, captions.shownFor("cy"))
        assertNull("a language it does not have", captions.shownFor("fr"))
    }

    @Test
    fun `a TV that reads no subtitle file gets the film in pieces that have them, but only while they are on`() {
        assertNull(sentTo(Takes.NO, withSubtitles(on = "cy")).file)
        assertNotNull(sentTo(Takes.NO, withSubtitles(on = null)).file)
        assertNotNull(sentTo(Takes.NOT_SAID, withSubtitles(on = "cy")).subtitles)
    }
}

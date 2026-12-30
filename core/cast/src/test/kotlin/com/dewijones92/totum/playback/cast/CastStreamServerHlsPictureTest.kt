package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.domain.sending.Made
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.playback.cast.control.NoOriginal
import com.dewijones92.totum.playback.cast.control.TakesFile
import com.dewijones92.totum.playback.cast.control.TakesFiles
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch

class CastStreamServerHlsPictureTest {

    private val port = TestPorts.free()
    private val host = FakeCastHost("http://pi:$port")
    private val tv = FakeCastTv(CastScreen("Good TV", setOf(VideoCodecFamily.HEVC, VideoCodecFamily.AVC), 2160, true))
    private val dir = Files.createTempDirectory("cast-hls-picture").toFile()
    private val origins = mutableListOf<RangeOrigin>()
    private val server = CastStreamServer(
        engines = { FakeAudioEngine() },
        skipSilence = { false },
        host = host,
        tvs = tv,
        tools = null,
        port = port,
    )

    @After
    fun tidy() {
        server.stopAll()
        origins.forEach { it.close() }
    }

    private fun resource(name: String, saveAs: String = name): File = File(dir, saveAs).also {
        it.writeBytes(checkNotNull(javaClass.getResourceAsStream("/cast/$name")).use { stream -> stream.readBytes() })
    }

    private fun get(url: String, range: String? = null) =
        fetchFrom(url.replace("http://pi:$port", "http://127.0.0.1:$port"), range)

    private fun hls(item: CastItem): Pair<String, String> {
        val url = server.urlFor(item, CastFormat.HLS)!!
        return url.substringBeforeLast('/') to String(get(url).second)
    }

    private fun lines(text: String) = text.lines().filter { it.isNotBlank() }

    @Test
    fun `a downloaded MKV over HLS is a master of its picture and its processed sound, both cut by the one brain`() {
        val film = resource("hevc-audio-first.mkv", "film.mkv")

        val (base, master) = hls(CastItem("film", film.path, durationMs = 4_000))

        assertTrue(master, master.contains("#EXT-X-MEDIA:TYPE=AUDIO"))
        assertTrue(master, master.contains("URI=\"hls-audio.m3u8\""))
        assertTrue(master, master.contains("CODECS=\"hev1."))
        assertTrue(master, master.contains(",mp4a.40.2\""))
        assertTrue(master, master.contains("AUDIO=\"sound\""))
        assertEquals("hls-video.m3u8", lines(master).last())
        val video = String(get("$base/hls-video.m3u8").second)
        assertTrue(video, video.contains("#EXT-X-MAP:URI=\"video/init.mp4\""))
        assertEquals(
            listOf("video/0.m4s", "video/1.m4s", "video/2.m4s", "video/3.m4s"),
            lines(video).filter {
                it.startsWith("video/") && it.endsWith(".m4s")
            }
        )
        assertTrue(video, video.trimEnd().endsWith("#EXT-X-ENDLIST"))
        assertEquals("ftyp", String(get("$base/video/init.mp4").second, 4, 4))
        assertEquals("moof", String(get("$base/video/0.m4s").second, 4, 4))
        val sound = String(get("$base/hls-audio.m3u8").second)
        assertTrue(sound, sound.contains("audio/0.m4s"))
        assertEquals("moof", String(get("$base/audio/0.m4s").second, 4, 4))
        assertTrue(tv.sent.toString(), tv.sent.containsKey("film"))
        assertTrue(tv.refused.isEmpty())
    }

    @Test
    fun `a film that is repackaged whole first keeps its picture over HLS`() {
        val whole = resource("avc-fragmented-sidx.mp4", "whole.mp4")
        val ffmpeg = File(dir, "ffmpeg").apply {
            writeText("#!/bin/sh\nfor last; do :; done\ncp '${whole.path}' \"${'$'}last\"\n")
            setExecutable(true)
        }
        val tools = MediaTools(ffmpeg, null, File(dir, "cache"), File(dir, "keep"))
        val withTools = CastStreamServer({ FakeAudioEngine() }, { false }, host, tv, tools, port)
        val film = resource("picture.ts", "film.ts")

        val url = withTools.urlFor(CastItem("film", film.path, durationMs = 6_000), CastFormat.HLS)!!
        val master = String(get(url).second)
        val video = String(get(url.substringBeforeLast('/') + "/hls-video.m3u8").second)

        assertTrue(master, master.contains("RESOLUTION=320x180"))
        assertEquals(video, 3, lines(video).count { it.startsWith("#EXT-X-BYTERANGE:") })
        withTools.stopAll()
    }

    @Test
    fun `an unknown device is given HEVC in pieces only where a refusal finds another way`() {
        tv.screen = null
        val film = CastItem("film", resource("hevc-audio-first.mkv", "film.mkv").path, durationMs = 4_000)

        val walked = server.walk(WantedThere(film, "TV", CastFormat.HLS, TakesFiles { NO_MATROSKA }, ::hasPicture))
        val atOnce = hls(film).second

        assertTrue(walked.url, String(get(walked.url!!).second).contains("CODECS=\"hev1."))
        assertFalse(atOnce, atOnce.contains("hev1"))
    }

    private fun hasPicture(url: String): Boolean = server.sendsPicture(url) == true

    @Test
    fun `a downloaded MP4 that is not fragmented is cut the same way over HLS`() {
        val film = resource("avc-bframes-moov-faststart.mp4", "clip.mp4")

        val (base, master) = hls(CastItem("clip", film.path, durationMs = 4_000))

        assertTrue(master, master.contains("CODECS=\"avc1."))
        assertTrue(String(get("$base/hls-video.m3u8").second).contains("video/0.m4s"))
        assertEquals(200, get("$base/video/0.m4s").first)
    }

    @Test
    fun `a fragmented MP4 is listed by byte range, and each range is served from the file as asked`() {
        val film = resource("avc-fragmented-sidx.mp4", "fragmented.mp4")
        val bytes = film.readBytes()

        val (base, master) = hls(CastItem("frag", film.path, durationMs = 6_000))

        assertTrue(master, master.contains("RESOLUTION=320x180"))
        val video = String(get("$base/hls-video.m3u8").second)
        assertTrue(video, video.contains("#EXT-X-MAP:URI=\"video.mp4\",BYTERANGE=\"778@0\""))
        val ranges = lines(video).filter { it.startsWith("#EXT-X-BYTERANGE:") }.map { it.substringAfter(':') }
        assertEquals(3, ranges.size)
        assertEquals(3, lines(video).count { it == "video.mp4" })
        assertEquals(3, lines(video).count { it.startsWith("#EXTINF:2.000") })
        ranges.forEach { range ->
            val (length, first) = range.split('@').map(String::toInt)
            val served = get("$base/video.mp4", "bytes=$first-${first + length - 1}")
            assertEquals(206, served.first)
            assertEquals("moof", String(served.second, 4, 4))
            assertTrue(served.second.contentEquals(bytes.copyOfRange(first, first + length)))
        }
        val init = get("$base/video", "bytes=0-777")
        assertEquals("ftyp", String(init.second, 4, 4))
        assertTrue(init.second.contentEquals(bytes.copyOfRange(0, 778)))
    }

    @Test
    fun `whether a picture is sent is known from the file and the choice, and not for an address that is no session`() {
        val film = CastItem("film", resource("avc.mkv", "film.mkv").path, durationMs = 4_000)
        fun sent(item: CastItem) = server.sendsPicture(server.urlFor(item, CastFormat.HLS)!!)

        assertEquals(true, sent(film))
        assertEquals("sound by choice", false, sent(film.soundOnly()))
        assertEquals(false, sent(CastItem("song", resource("song.mp3").path)))
        assertEquals("HLS carries no VP9", false, sent(CastItem("vp9", resource("vp9-320x180.webm").path)))
        assertNull(server.sendsPicture("http://phone:$port/c/0123456789abcdef/hls.m3u8"))
        assertNull(server.sendsPicture("https://home.example/cast-out/ab/hls.m3u8"))
    }

    @Test
    fun `a file that breaks its reader leaves the picture unknown and ends nothing`() {
        val broken = object : AudioEngine by FakeAudioEngine() {
            override fun probe(): AudioProbe = error("a box of a length that cannot be")
        }
        val itsPort = TestPorts.free()
        val its = CastStreamServer(
            engines = { broken },
            skipSilence = { false },
            host = FakeCastHost("http://pi:$itsPort"),
            tvs = tv,
            tools = null,
            port = itsPort,
        )
        try {
            assertNull(its.sendsPicture(its.urlFor(CastItem("bad", resource("avc.mkv").path), CastFormat.HLS)!!))
        } finally {
            its.stopAll()
        }
    }

    @Test
    fun `a film that is slow to get ready is asked no longer than the limit, and the TV still gets its picture`() {
        val opened = CountDownLatch(1)
        val slow = object : AudioEngine by FakeAudioEngine() {
            override fun probe(): AudioProbe = FakeAudioEngine().probe().also { opened.await() }
        }
        val itsPort = TestPorts.free()
        val its = CastStreamServer(
            engines = { slow },
            skipSilence = { false },
            host = FakeCastHost("http://127.0.0.1:$itsPort"),
            tvs = tv,
            tools = null,
            port = itsPort,
            lookMs = 50,
        )
        try {
            val url = its.urlFor(CastItem("slow", resource("avc.mkv").path, durationMs = 4_000), CastFormat.HLS)!!

            assertNull(its.sendsPicture(url))

            opened.countDown()
            assertEquals("hls-video.m3u8", lines(String(fetchFrom(url).second)).last())
        } finally {
            opened.countDown()
            its.stopAll()
        }
    }

    @Test
    fun `a fragmented MP4 at an address is probed, indexed and relayed by range`() {
        val origin = RangeOrigin(mapOf("film.mp4" to resource("avc-fragmented-sidx.mp4"))).also { origins += it }

        val (base, _) = hls(CastItem("remote", origin.url("film.mp4"), durationMs = 6_000))

        val video = String(get("$base/hls-video.m3u8").second)
        assertEquals(3, lines(video).count { it.startsWith("#EXT-X-BYTERANGE:") })
        val first = lines(video).first { it.startsWith("#EXT-X-BYTERANGE:") }.substringAfter(':')
        val (length, at) = first.split('@').map(String::toInt)
        val served = get("$base/video", "bytes=$at-${at + length - 1}")
        assertEquals("moof", String(served.second, 4, 4))
    }

    @Test
    fun `a picture the device cannot show is refused and the same address is the sound alone`() {
        tv.screen = CastScreen("Plain TV", setOf(VideoCodecFamily.AVC), 1080, known = true)
        val film = resource("hevc-audio-first.mkv", "film.mkv")

        val (base, text) = hls(CastItem("film", film.path, durationMs = 4_000))

        assertFalse(text, text.contains("#EXT-X-STREAM-INF"))
        assertTrue(text, text.contains("#EXT-X-MAP:URI=\"audio/init.mp4\""))
        assertTrue(tv.refused.toString(), tv.refused["film"]!!.isNotEmpty())
        assertEquals(404, get("$base/hls-video.m3u8").first)
    }

    private fun kodi(
        name: String,
        saveAs: String = name,
        format: CastFormat = CastFormat.HLS_FFMPEG,
        id: String = "film",
    ): Pair<String, String> {
        tv.screen = CastScreen(
            "Kodi",
            setOf(VideoCodecFamily.AVC, VideoCodecFamily.HEVC, VideoCodecFamily.VP9, VideoCodecFamily.AV1),
            2160,
            known = false,
        )
        val url = server.urlFor(CastItem(id, resource(name, saveAs).path, durationMs = 4_000), format)!!
        return url.substringBeforeLast('/') to String(get(url).second)
    }

    @Test
    fun `an ffmpeg-based HLS player is sent a VP9 WebM as a picture cut into fMP4 segments`() {
        val (base, master) = kodi("vp9-320x180.webm", "film.webm")

        assertTrue(master, master.contains("#EXT-X-STREAM-INF"))
        assertTrue(master, master.contains("CODECS=\"vp09."))
        assertEquals(
            listOf("video/0.m4s", "video/1.m4s", "video/2.m4s", "video/3.m4s"),
            lines(String(get("$base/hls-video.m3u8").second)).filter { it.startsWith("video/") && it.endsWith(".m4s") },
        )
        val init = get("$base/video/init.mp4").second
        assertEquals("ftyp", String(init, 4, 4))
        assertTrue(String(init, Charsets.ISO_8859_1).contains("vpcC"))
        assertEquals("moof", String(get("$base/video/0.m4s").second, 4, 4))
        assertTrue(tv.refused.toString(), tv.refused.isEmpty())
    }

    @Test
    fun `an ffmpeg-based HLS player is sent an AV1 MKV, a VP9 MP4 and an AV1 MP4 the same way`() {
        listOf(
            Triple("av1-320x180.mkv", "film.mkv", "av01."),
            Triple("vp9-320x180.mp4", "film.mp4", "vp09."),
            Triple("av1-320x180.mp4", "film.mp4", "av01."),
        ).forEach { (name, saveAs, codec) ->
            val (base, master) = kodi(name, saveAs, id = name)

            assertTrue("$name: $master", master.contains("CODECS=\"$codec"))
            assertEquals(name, "moof", String(get("$base/video/0.m4s").second, 4, 4))
            assertTrue("$name: ${tv.refused}", tv.refused.isEmpty())
        }
    }

    @Test
    fun `the same VP9 and AV1 files at an address stay sound only over plain HLS and DASH, for every other target`() {
        val names = listOf("vp9-320x180.webm", "av1-320x180.mkv", "vp9-320x180.mp4", "av1-320x180.mp4")
        val origin = RangeOrigin(names.associateWith { resource(it, "o-$it") }).also { origins += it }
        tv.screen = CastScreen(
            "Kodi",
            setOf(VideoCodecFamily.AVC, VideoCodecFamily.HEVC, VideoCodecFamily.VP9, VideoCodecFamily.AV1),
            2160,
            known = false,
        )

        names.forEach { name ->
            listOf(CastFormat.HLS, CastFormat.DASH).forEach { format ->
                val id = "$name-$format"
                val url = server.urlFor(CastItem(id, origin.url(name), durationMs = 4_000), format)!!

                assertFalse(
                    "$name over $format",
                    String(get(url).second).let { it.contains("vp09.") || it.contains("av01.") }
                )
                assertTrue("$name over $format: ${tv.refused}", tv.refused[id]?.isNotEmpty() == true)
                assertEquals("$name over $format", 404, get("${url.substringBeforeLast('/')}/hls-video.m3u8").first)
            }
        }
    }

    @Test
    fun `a downloaded film is repackaged only for a TV that could show its picture afterwards`() {
        tv.screen = CastScreen("Good TV", setOf(VideoCodecFamily.AVC, VideoCodecFamily.VP9), 2160, known = true)
        fun open(id: String, format: CastFormat) {
            val film = resource("vp9-320x180.webm", "$id.webm")
            get(server.urlFor(CastItem(id, film.path, durationMs = 4_000), format)!!)
        }

        open("over-hls", CastFormat.HLS)
        open("over-dash", CastFormat.DASH)

        val repackaged = tv.everythingTold.filter { (it.picture as? Part.Sent)?.made is Made.Repackaged }
        assertEquals(listOf("over-dash"), repackaged.map { it.itemId }.distinct())
        assertTrue(tv.refused.toString(), tv.refused["over-hls"]?.isNotEmpty() == true)
    }

    @Test
    fun `an ffmpeg-based HLS player is sent a VP9 WebM and an AV1 MKV at an address cut the same way`() {
        val names = listOf("vp9-320x180.webm", "av1-320x180.mkv")
        val origin = RangeOrigin(names.associateWith { resource(it, "o-$it") }).also { origins += it }
        tv.screen = CastScreen(
            "Kodi",
            setOf(VideoCodecFamily.AVC, VideoCodecFamily.VP9, VideoCodecFamily.AV1),
            2160,
            known = false,
        )

        names.zip(listOf("vp09.", "av01.")).forEach { (name, codec) ->
            val url = server.urlFor(CastItem(name, origin.url(name), durationMs = 4_000), CastFormat.HLS_FFMPEG)!!

            assertTrue(name, String(get(url).second).contains("CODECS=\"$codec"))
            assertEquals(name, "moof", String(get("${url.substringBeforeLast('/')}/video/0.m4s").second, 4, 4))
            assertTrue("$name: ${tv.refused}", tv.refused.isEmpty())
        }
    }

    @Test
    fun `a device that cannot show AV1 is still refused it over the ffmpeg HLS, and keeps VP9`() {
        tv.screen = CastScreen("Kodi", setOf(VideoCodecFamily.AVC, VideoCodecFamily.VP9), 2160, known = false)
        val av1 = server.urlFor(
            CastItem("av1", resource("av1-320x180.mkv", "a.mkv").path, durationMs = 4_000),
            CastFormat.HLS_FFMPEG,
        )!!
        val vp9 = server.urlFor(
            CastItem("vp9", resource("vp9-320x180.webm", "v.webm").path, durationMs = 4_000),
            CastFormat.HLS_FFMPEG,
        )!!

        assertFalse(String(get(av1).second).contains("#EXT-X-STREAM-INF"))
        assertTrue(String(get(vp9).second).contains("CODECS=\"vp09."))
        assertTrue(tv.refused.toString(), tv.refused["av1"]?.isNotEmpty() == true)
        assertNull(tv.refused["vp9"])
    }

    @Test
    fun `a device of unknown ability is assumed to take H264 only over HLS, and anything over DASH as before`() {
        tv.screen = null
        val film = resource("hevc-audio-first.mkv", "film.mkv")

        val over = server.urlFor(CastItem("film", film.path, durationMs = 4_000), CastFormat.HLS)!!
        val playlist = String(get(over).second)
        val dash = String(get(server.urlFor(CastItem("dash", film.path, durationMs = 4_000))!!).second)

        assertFalse(playlist, playlist.contains("#EXT-X-STREAM-INF"))
        assertTrue(dash, dash.contains("contentType=\"video\""))
    }

    @Test
    fun `an item that is sound by choice is the sound playlist itself, with no master`() {
        val film = resource("avc.mkv", "film.mkv")

        val (_, text) = hls(CastItem("film", film.path, durationMs = 4_000).soundOnly())

        assertFalse(text, text.contains("#EXT-X-STREAM-INF"))
        assertTrue(text, text.contains("#EXT-X-MAP:URI=\"audio/init.mp4\""))
    }

    @Test
    fun `a ladder offers HLS only the rungs it can carry, never the VP9 above them`() {
        val avc = RangeOrigin(mapOf("googlevideo.com/avc.mp4" to resource("avc-fragmented-sidx.mp4"))).also {
            origins += it
        }
        val avcUrl = avc.url("googlevideo.com/avc.mp4")
        val ladder = listOf(
            CastRung("http://127.0.0.1:1/googlevideo.com/vp9-2160", 2160, "vp09.00.50.08"),
            CastRung(avcUrl, 1080, "avc1.64001e"),
        )
        tv.screen = CastScreen.of("OLED65C24LA")

        val item = CastItem(
            "yt",
            avcUrl,
            separateAudioUrl = "https://example.com/a.m4a",
            ladder = ladder,
            durationMs = 6_000,
        )

        val lines = CopyOnWriteArrayList<String>()
        Diag.sink = Diag.Sink { _, _, message, _ -> lines += message }
        val (base, master) = try {
            hls(item)
        } finally {
            Diag.sink = Diag.Sink { _, _, _, _ -> }
        }

        assertTrue(master, master.contains("CODECS=\"avc1."))
        assertTrue(lines.joinToString("\n"), lines.none { it.contains("could not read 2160p") })
        val video = String(get("$base/hls-video.m3u8").second)
        assertTrue(video, video.contains("#EXT-X-MAP:URI=\"video/r0.mp4\",BYTERANGE=\"778@0\""))
        assertEquals(3, lines(video).count { it == "video/r0.mp4" })
        assertEquals("ftyp", String(get("$base/video/r0.mp4", "bytes=0-777").second, 4, 4))
        assertNull(tv.refused["yt"])
    }

    @Test
    fun `every piece of a picture and its sound has a file ending an FFmpeg player lets through`() {
        val origin = RangeOrigin(mapOf("googlevideo.com/avc.mp4" to resource("avc-fragmented-sidx.mp4")))
            .also { origins += it }
        val split = origin.url("googlevideo.com/avc.mp4")
        val items = listOf(
            CastItem("cut", resource("avc.mkv").path, durationMs = 4_000),
            CastItem("whole", resource("avc-fragmented-sidx.mp4").path, durationMs = 6_000),
            CastItem("split", split, split, ladder = listOf(CastRung(split, 1080, "avc1.64001e")), durationMs = 6_000),
        )

        items.forEach { item ->
            val (base, _) = hls(item)
            val pieces = listOf("hls-video.m3u8", "hls-audio.m3u8").flatMap { list ->
                val text = String(get("$base/$list").second)
                val inits = Regex("#EXT-X-MAP:URI=\"([^\"]+)\"").findAll(text).map { it.groupValues[1] }
                lines(text).filterNot { it.startsWith("#") } + inits
            }

            assertTrue(item.mediaId, pieces.isNotEmpty())
            assertEquals(item.mediaId, emptyList<String>(), pieces.filterNot { it.substringAfterLast('.') in FFMPEG })
        }
    }

    @Test
    fun `HLS master carries subtitle tracks and CastStreamServer serves their playlists and WebVTT with CORS`() {
        val film = resource("avc.mkv", "film-subs.mkv")
        val vttFile = File(dir, "track-en.vtt").apply {
            writeText("WEBVTT\n\n00:00:01.000 --> 00:00:03.000 align:start\nHello <c>world</c>\n")
        }
        val srtFile = File(dir, "track-cy.srt").apply {
            writeText("1\n00:00:01,000 --> 00:00:03,000\nBore da\n")
        }
        val item = CastItem(
            mediaId = "film-subs",
            uri = film.path,
            durationMs = 4_000,
            subtitles = listOf(
                CastSubtitleSource(vttFile.path, "en", "English"),
                CastSubtitleSource(srtFile.path, "cy", "Welsh"),
            ),
            defaultSubtitleLanguage = "en",
        )

        val (base, master) = hls(item)

        assertTrue(master, master.contains("#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID=\"subs\",NAME=\"English\""))
        assertTrue(master, master.contains("LANGUAGE=\"en\",DEFAULT=YES,AUTOSELECT=YES,URI=\"subtitles/0.m3u8\""))
        assertTrue(master, master.contains("LANGUAGE=\"cy\",DEFAULT=NO,AUTOSELECT=NO,URI=\"subtitles/1.m3u8\""))
        assertTrue(master, master.contains(",SUBTITLES=\"subs\""))
        assertEquals("the list says English", 0, server.captionsOf("film-subs")?.shown)
        server.urlFor(item, CastFormat.DASH)
        assertNull("told while it plays", server.captionsOf("film-subs"))

        val localBase = base.replace("http://pi:$port", "http://127.0.0.1:$port")
        val subPlaylistConn = java.net.URL("$localBase/subtitles/0.m3u8")
            .openConnection() as java.net.HttpURLConnection
        try {
            assertEquals(200, subPlaylistConn.responseCode)
            assertEquals("*", subPlaylistConn.getHeaderField("Access-Control-Allow-Origin"))
            assertTrue(
                subPlaylistConn.contentType.orEmpty(),
                subPlaylistConn.contentType.orEmpty().contains("mpegurl", ignoreCase = true),
            )
            val subPlaylist = subPlaylistConn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            assertTrue(subPlaylist, subPlaylist.contains("#EXT-X-PLAYLIST-TYPE:VOD"))
            assertTrue(subPlaylist, subPlaylist.lines().contains("0.vtt"))
            assertTrue(subPlaylist, subPlaylist.contains("#EXT-X-ENDLIST"))
        } finally {
            subPlaylistConn.disconnect()
        }

        val vttConn = java.net.URL("$localBase/subtitles/0.vtt").openConnection() as java.net.HttpURLConnection
        try {
            assertEquals(200, vttConn.responseCode)
            assertEquals("*", vttConn.getHeaderField("Access-Control-Allow-Origin"))
            assertTrue(vttConn.contentType.orEmpty().startsWith("text/vtt"))
            val body = vttConn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            assertTrue(body, body.startsWith("WEBVTT"))
            assertTrue(body, body.contains("Hello world"))
            assertFalse(body, body.contains("<c>"))
        } finally {
            vttConn.disconnect()
        }

        val srtReply = get("$base/subtitles/1.vtt")
        assertEquals(200, srtReply.first)
        val converted = String(srtReply.second, Charsets.UTF_8)
        assertTrue(converted, converted.startsWith("WEBVTT"))
        assertTrue(converted, converted.contains("00:00:01.000 --> 00:00:03.000"))
        assertTrue(converted, converted.contains("Bore da"))

        assertEquals(404, get("$base/subtitles/9.m3u8").first)
        assertEquals(404, get("$base/subtitles/9.vtt").first)
    }

    @Test
    fun `HLS master omits subtitles cleanly when the item has no subtitle tracks`() {
        val film = resource("avc.mkv", "film-no-subs.mkv")

        val (_, master) = hls(CastItem("film-no-subs", film.path, durationMs = 4_000))

        assertFalse(master, master.contains("SUBTITLES"))
    }

    private companion object {
        val FFMPEG = setOf("mp4", "m4s")
        val NO_MATROSKA = TakesFile.No(NoOriginal.THIS_WAY_CANNOT_CARRY_IT)
    }
}

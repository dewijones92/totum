package com.dewijones92.totum.playback.cast.control

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import kotlin.concurrent.thread

class DlnaControlTest {

    private val renderer = FakeRenderer()
    private var now = 100_000L
    private val ended = mutableListOf<Boolean>()
    private val lost = mutableListOf<String>()

    @After
    fun tidy() = renderer.close()

    private fun control(r: FakeRenderer = renderer) = DlnaControl(
        r.descriptionUrl,
        "Fake",
        clock = { now },
        polls = false,
    ).also {
        it.onEnded = { failed -> ended += failed }
        it.onLost = { reason -> lost += reason }
    }

    private fun ready(c: DlnaControl = control()): DlnaControl = c.also { assertTrue(runSuspend { it.reachable() }) }

    @Test
    fun `a renderer is found from its description, its sink and its volume are read, and nothing is played or set`() {
        val c = ready()

        assertEquals("Fake", c.model)
        assertEquals(30, c.volumePercent())
        assertEquals(listOf("GetProtocolInfo", "GetVolume"), renderer.actions())
    }

    @Test
    fun `a description that is not there or not a renderer is not reachable`() {
        val gone = FakeRenderer().also { it.close() }
        assertFalse(runSuspend { control(gone).reachable() })
        assertFalse(runSuspend { DlnaControl("http://127.0.0.1:1/none.xml", "Nobody", polls = false).reachable() })
    }

    @Test
    fun `a load stops what was there, sets the address with DIDL naming the advertised format, and plays`() {
        val c = ready()

        c.load("http://pi:8771/c/ab/hls.m3u8", "application/vnd.apple.mpegurl", "Talk & Tea", 0, picture = false)

        assertEquals(ONE_LOAD, renderer.actions().drop(2))
        val set = renderer.last("SetAVTransportURI")
        assertEquals("http://pi:8771/c/ab/hls.m3u8", set.args["CurrentURI"])
        val didl = set.args.getValue("CurrentURIMetaData")
        assertTrue(didl, didl.contains("protocolInfo=\"http-get:*:application/x-mpegURL:*\""))
        assertTrue(didl, didl.contains("<dc:title>Talk &amp; Tea</dc:title>"))
        assertEquals("1", renderer.last("Play").args["Speed"])
    }

    @Test
    fun `a new film waits until the old one is gone, so it gets the screen`() {
        val c = ready()
        renderer.letsGoMs = 400

        repeat(3) { n ->
            c.load("http://phone/c/$n/hls.m3u8", "application/vnd.apple.mpegurl", "Film $n", 0, picture = true)
            assertTrue("film $n", renderer.hasTheScreen)
        }
    }

    @Test
    fun `a look at the TV while the old film goes is not the end of the new one`() {
        val c = ready()
        fun load() = c.load("http://phone/c/a/hls.m3u8", "application/vnd.apple.mpegurl", "Film", 0, picture = true)
        load()
        c.poll()
        assertEquals(true, c.reading()?.playsNow)
        renderer.letsGoMs = 1_500

        val loading = thread { load() }
        var looks = 0
        while (loading.isAlive) {
            c.poll()
            looks++
            Thread.sleep(20)
        }

        assertTrue("$looks looks", looks > 10)
        assertEquals(emptyList<Boolean>(), ended)
        assertTrue(renderer.hasTheScreen)
    }

    @Test
    fun `a TV that never says that it has stopped, or does not say at all, still gets the new film`() {
        val c = ready()
        fun sent(film: String): String? {
            c.load("http://phone/c/$film", "application/vnd.apple.mpegurl", "Film", 0, picture = true)
            return renderer.last("SetAVTransportURI").args["CurrentURI"]
        }
        sent("first")

        renderer.letsGoMs = 60_000
        assertEquals("http://phone/c/second", sent("second"))
        renderer.refuse = setOf("GetTransportInfo")
        assertEquals("http://phone/c/third", sent("third"))
        renderer.refuse = setOf("Stop")
        assertEquals("http://phone/c/fourth", sent("fourth"))
        assertEquals(emptyList<Boolean>(), ended)
    }

    @Test
    fun `a TV that is silent while it lets go holds the new film up for no longer than one that says it still plays`() {
        val c = ready()
        renderer.slow = "GetTransportInfo" to 6_000L

        val began = System.nanoTime()
        c.load("http://phone/c/a/hls.m3u8", "application/vnd.apple.mpegurl", "Film", 0, picture = true)

        val tookMs = (System.nanoTime() - began) / 1_000_000
        assertEquals(ONE_LOAD, renderer.actions().drop(2))
        assertTrue("given within $tookMs ms", tookMs in 2_900..5_000)
        assertEquals(emptyList<Boolean>(), ended)
    }

    private fun described(r: FakeRenderer): Pair<String, String> {
        val didl = r.last("SetAVTransportURI").args.getValue("CurrentURIMetaData")
        return didl.substringAfter("<upnp:class>").substringBefore("</upnp:class>") to
            didl.substringAfter("protocolInfo=\"http-get:*:").substringBefore(":")
    }

    @Test
    fun `what is sent with its picture is a video to every renderer, and what is sent as sound is music`() {
        val lists = "http-get:*:video/mp4:*,http-get:*:application/vnd.apple.mpegurl:*,http-get:*:audio/mpeg:*"
        FakeRenderer(sink = lists).use { r ->
            val c = ready(control(r))

            c.load("http://phone/c/a/hls.m3u8", "application/vnd.apple.mpegurl", "Film", 0, picture = true)
            assertEquals("object.item.videoItem" to "application/vnd.apple.mpegurl", described(r))

            c.load("http://phone/c/b/hls.m3u8", "application/vnd.apple.mpegurl", "Song", 0, picture = false)
            assertEquals("object.item.audioItem.musicTrack" to "application/vnd.apple.mpegurl", described(r))
        }
    }

    @Test
    fun `a picture is never sent under a name for sound, though it is the only list the renderer names`() {
        FakeRenderer(sink = "http-get:*:audio/mpegurl:*,http-get:*:video/mp4:*").use { r ->
            val c = ready(control(r))

            c.load("http://phone/c/a/hls.m3u8", "application/vnd.apple.mpegurl", "Film", 0, picture = true)
            assertEquals("object.item.videoItem" to "application/vnd.apple.mpegurl", described(r))

            c.load("http://phone/c/b/hls.m3u8", "application/vnd.apple.mpegurl", "Song", 0, picture = false)
            assertEquals("object.item.audioItem.musicTrack" to "audio/mpegurl", described(r))
        }
    }

    @Test
    fun `a speaker that lists only sound is told of music in a type it lists, also for a film`() {
        FakeRenderer(sink = "http-get:*:audio/mpeg:*,http-get:*:audio/mpegurl:*").use { r ->
            val c = ready(control(r))

            c.load("http://phone/c/a/hls.m3u8", "application/vnd.apple.mpegurl", "Film", 0, picture = true)

            assertFalse(c.showsPictures)
            assertEquals("object.item.audioItem.musicTrack" to "audio/mpegurl", described(r))
        }
    }

    @Test
    fun `a load waits longer than a question does, so a TV that is slow to open a stream has not refused it`() {
        val patient = JdkUpnpHttp()
        val hasty = object : UpnpHttp by patient {
            override fun post(url: String, headers: Map<String, String>, body: String): UpnpAnswer {
                if ("AVTransport" in headers.getValue("SOAPACTION")) throw SocketTimeoutException("Read timed out")
                return patient.post(url, headers, body)
            }
        }
        val c = DlnaControl(renderer.descriptionUrl, "Slow", http = hasty, polls = false, loadHttp = patient)
        c.onEnded = { failed -> ended += failed }
        ready(c)

        c.load("http://phone/c/a/hls.m3u8", "application/vnd.apple.mpegurl", "Film", 0, picture = true)

        assertEquals(ONE_LOAD, renderer.actions().drop(2))
        assertEquals(emptyList<Boolean>(), ended)
    }

    @Test
    fun `a TV that needs longer than a question may take to open a stream has loaded it`() {
        val c = ready()
        renderer.slow = "SetAVTransportURI" to 8_500L

        c.load("http://phone/c/a/hls.m3u8", "application/vnd.apple.mpegurl", "Film", 0, picture = true)

        assertEquals(ONE_LOAD, renderer.actions().drop(2))
        assertEquals(emptyList<Boolean>(), ended)
    }

    @Test
    fun `a play never sets a volume, not at the load and not while it is polled`() {
        val c = ready()

        c.load("http://pi/x/hls.m3u8", "application/vnd.apple.mpegurl", "T", 5_000, picture = false)
        c.poll()
        c.poll()

        assertEquals(0, renderer.count("SetVolume"))
        assertEquals(30, renderer.volume)
    }

    @Test
    fun `polling reads the renderer's own position and length, and runs on from there between polls`() {
        val c = ready()
        c.load("http://pi/x/hls.m3u8", "application/vnd.apple.mpegurl", "T", 0, picture = false)
        renderer.relTime = "0:01:05"
        renderer.trackDuration = "0:10:00"

        c.poll()
        val reading = c.reading()!!

        assertEquals(65_000L, reading.positionMs)
        assertEquals(600_000L, reading.durationMs)
        assertTrue(reading.playing)
        now += 2_000
        assertEquals(67_000L, reading.positionAt(now))
    }

    @Test
    fun `a length the renderer does not know is no length`() {
        val c = ready()
        c.load("http://pi/x/hls.m3u8", "application/vnd.apple.mpegurl", "T", 0, picture = false)
        renderer.trackDuration = "NOT_IMPLEMENTED"

        c.poll()

        assertNull(c.reading()!!.durationMs)
    }

    @Test
    fun `a place to start at is sought once the renderer is playing, not before`() {
        val c = ready()
        c.load("http://pi/x/hls.m3u8", "application/vnd.apple.mpegurl", "T", 125_000, picture = false)
        assertEquals(0, renderer.count("Seek"))

        c.poll()
        c.poll()

        assertEquals(1, renderer.count("Seek"))
        assertEquals("REL_TIME", renderer.last("Seek").args["Unit"])
        assertEquals("0:02:05", renderer.last("Seek").args["Target"])
    }

    @Test
    fun `a start the renderer plays past is sought again, and not on a renderer that says no place`() {
        val c = ready()
        c.load("http://pi/x/hls.m3u8", "application/vnd.apple.mpegurl", "T", 125_000, picture = false)
        val told = (0L..3L).map { UpnpTime.format(it * 1_000) }
        told.forEach { place -> pollAt(c, place) }
        assertEquals(2, renderer.count("Seek"))
        assertEquals("0:02:05", renderer.last("Seek").args["Target"])

        c.load("http://pi/y/hls.m3u8", "application/vnd.apple.mpegurl", "U", 125_000, picture = false)
        repeat(30) { pollAt(c, "NOT_IMPLEMENTED") }

        assertEquals("one more for the second item", 3, renderer.count("Seek"))
    }

    private fun pollAt(c: DlnaControl, place: String) {
        now += 1_000
        renderer.relTime = place
        c.poll()
    }

    @Test
    fun `a seek before the renderer has played is held and sent once it plays, and it beats the start place`() {
        val c = ready()
        c.load("http://pi/x/hls.m3u8", "application/vnd.apple.mpegurl", "T", 125_000, picture = false)
        renderer.transportState = "TRANSITIONING"

        c.seek(1_020_285)
        assertEquals(0, renderer.count("Seek"))

        renderer.transportState = "PLAYING"
        c.poll()
        c.poll()

        assertEquals(1, renderer.count("Seek"))
        assertEquals("0:17:00", renderer.last("Seek").args["Target"])
    }

    @Test
    fun `a newer seek before the renderer has played replaces the held one`() {
        val c = ready()
        c.load("http://pi/x/hls.m3u8", "application/vnd.apple.mpegurl", "T", 0, picture = false)
        renderer.transportState = "TRANSITIONING"

        c.seek(1_020_285)
        c.seek(1_061_450)
        renderer.transportState = "PLAYING"
        c.poll()

        assertEquals(1, renderer.count("Seek"))
        assertEquals("0:17:41", renderer.last("Seek").args["Target"])
    }

    @Test
    fun `pause, resume, seek and stop are the renderer's own actions`() {
        val c = ready()
        c.load("http://pi/x/hls.m3u8", "application/vnd.apple.mpegurl", "T", 0, picture = false)
        c.poll()

        c.pause(true)
        assertEquals("PAUSED_PLAYBACK", renderer.transportState)
        c.pause(false)
        assertEquals("PLAYING", renderer.transportState)
        c.seek(61_000)
        assertEquals("0:01:01", renderer.last("Seek").args["Target"])
        assertEquals("until the next look the place is our guess", true, c.reading()?.isOwnGuess)
        c.poll()
        assertEquals("then it is the TV's word", false, c.reading()?.isOwnGuess)
        c.stop()

        assertEquals("STOPPED", renderer.transportState)
        assertNull(c.reading())
        assertTrue(ended.isEmpty())
    }

    @Test
    fun `the volume slider writes the renderer's master volume and is read back`() {
        val c = ready()

        c.volume(12)

        assertEquals("Master", renderer.last("SetVolume").args["Channel"])
        assertEquals(12, renderer.volume)
        assertEquals(12, c.volumePercent())
    }

    @Test
    fun `a renderer with no volume control is told nothing and reports none`() {
        FakeRenderer(withVolume = false).use { quiet ->
            val c = ready(control(quiet))

            c.volume(40)

            assertNull(c.volumePercent())
            assertEquals(0, quiet.count("SetVolume"))
        }
    }

    @Test
    fun `an item that played and then stopped is over, once, and not failed`() {
        val c = ready()
        c.load("http://pi/x/hls.m3u8", "application/vnd.apple.mpegurl", "T", 0, picture = false)
        c.poll()

        renderer.transportState = "STOPPED"
        c.poll()
        c.poll()

        assertEquals(listOf(false), ended)
    }

    @Test
    fun `a renderer that reports an error is a failed item`() {
        val c = ready()
        c.load("http://pi/x/hls.m3u8", "application/vnd.apple.mpegurl", "T", 0, picture = false)
        renderer.transportState = "STOPPED"
        renderer.transportStatus = "ERROR_OCCURRED"

        c.poll()

        assertEquals(listOf(true), ended)
    }

    @Test
    fun `a renderer that never starts is a failed item once it has had its time, and not before`() {
        val c = ready()
        c.load("http://pi/x/hls.m3u8", "application/vnd.apple.mpegurl", "T", 0, picture = false)
        renderer.transportState = "STOPPED"

        c.poll()
        assertTrue(ended.isEmpty())
        now += 21_000
        c.poll()

        assertEquals(listOf(true), ended)
    }

    @Test
    fun `a refused load is a failed item and nothing is left loaded`() {
        val c = ready()
        renderer.refuse = setOf("SetAVTransportURI")

        c.load("http://pi/x/hls.m3u8", "application/vnd.apple.mpegurl", "T", 0, picture = false)
        c.poll()

        assertEquals(listOf(true), ended)
        assertEquals(0, renderer.count("Play"))
        assertEquals("only whether it had stopped", 1, renderer.count("GetTransportInfo"))
    }

    @Test
    fun `three missed polls in a row lose the renderer once`() {
        val c = ready()
        c.load("http://pi/x/hls.m3u8", "application/vnd.apple.mpegurl", "T", 0, picture = false)
        renderer.down = true

        repeat(5) { c.poll() }

        assertEquals(listOf("Fake stopped answering"), lost)
        assertTrue(ended.isEmpty())
    }

    @Test
    fun `a fresh item is not ended by the stopped state the item before left behind`() {
        val c = ready()
        c.load("http://pi/x/one/hls.m3u8", "application/vnd.apple.mpegurl", "One", 0, picture = false)
        c.poll()
        c.load("http://pi/x/two/hls.m3u8", "application/vnd.apple.mpegurl", "Two", 0, picture = false)
        renderer.transportState = "STOPPED"
        renderer.transportStatus = "OK"

        c.poll()

        assertTrue(ended.isEmpty())
    }

    @Test
    fun `a long queue costs the renderer nothing extra, each item is four actions and nothing is read ahead`() {
        val c = ready()
        val before = renderer.actions().size

        repeat(300) { c.load("http://pi/x/$it/hls.m3u8", "application/vnd.apple.mpegurl", "Item $it", 0, false) }

        assertEquals(before + 300 * ONE_LOAD.size, renderer.actions().size)
        assertEquals(300, renderer.count("SetAVTransportURI"))
        assertEquals(0, renderer.count("SetNextAVTransportURI"))
        assertEquals(1, renderer.count("GetProtocolInfo"))
    }

    @Test
    fun `an order answered with nothing or with a web page never throws`() {
        val c = ready()
        renderer.answers = mapOf("Stop" to "", "SetAVTransportURI" to "", "Play" to "")

        c.load("http://pi/x/hls.m3u8", "application/vnd.apple.mpegurl", "T", 0, picture = false)
        assertEquals("an empty answer to an order is a yes", emptyList<Boolean>(), ended)

        renderer.answers = listOf("Pause", "Seek", "SetVolume", "Stop").associateWith { "<html>busy<br></html>" }
        c.pause(true)
        c.volume(20)
        c.stop()
    }

    @Test
    fun `a poll answered with a web page or with nothing counts as no answer and keeps the place`() {
        listOf("<html>busy<br></html>", "").forEach { nonsense ->
            FakeRenderer().use { r ->
                lost.clear()
                val c = ready(control(r))
                c.load("http://pi/x/hls.m3u8", "application/vnd.apple.mpegurl", "T", 0, picture = false)
                r.relTime = "0:01:05"
                c.poll()
                r.answers = mapOf("GetPositionInfo" to nonsense)

                c.poll()
                assertEquals(65_000L, c.reading()?.positionMs)
                assertEquals(emptyList<String>(), lost)

                repeat(2) { c.poll() }
                assertEquals(1, lost.size)
            }
        }
    }

    @Test
    fun `the format a renderer lists is picked from its sink, whatever the case`() {
        assertEquals(
            "application/x-mpegURL",
            DlnaControl.hlsMimeFrom("http-get:*:audio/mpeg:*, http-get:*:application/x-mpegURL:*", picture = false),
        )
        val soundList = "http-get:*:Audio/MpegURL:DLNA.ORG_PN=X"
        assertEquals("Audio/MpegURL", DlnaControl.hlsMimeFrom(soundList, picture = false))
        assertNull(DlnaControl.hlsMimeFrom(soundList, picture = true))
        assertEquals(
            "application/x-hls",
            DlnaControl.hlsMimeFrom("$soundList,http-get:*:application/x-hls:*", picture = true),
        )
        assertNull(DlnaControl.hlsMimeFrom("http-get:*:audio/mpeg:*,http-get:*:video/mp4:*", picture = false))
        assertNull(DlnaControl.hlsMimeFrom("", picture = false))
    }

    @Test
    fun `a renderer that lists HLS or a video format is sent the picture, one that lists only sound is not`() {
        assertTrue(ready().showsPictures)
        FakeRenderer(sink = "http-get:*:video/mp4:*,http-get:*:audio/mpeg:*").use {
            assertTrue(ready(control(it)).showsPictures)
        }
        FakeRenderer(sink = "http-get:*:audio/mpeg:*,http-get:*:audio/L16:*").use {
            assertFalse(ready(control(it)).showsPictures)
        }
        assertTrue(control().showsPictures)
    }

    private fun takes(sink: String, type: String): TakesFile =
        FakeRenderer(sink = sink).use { ready(control(it)).takes(FileKind(type)) }

    @Test
    fun `a kind of file the renderer lists is taken under the name the renderer gives it`() {
        val sink = "http-get:*:Video/MP4:*,http-get:*:video/x-mkv:DLNA.ORG_PN=X,http-get:*:audio/x-m4a:*"

        assertEquals(TakesFile.As("Video/MP4"), takes(sink, "video/mp4"))
        assertEquals(TakesFile.As("video/x-mkv"), takes(sink, "video/x-matroska"))
        assertEquals(TakesFile.As("audio/x-m4a"), takes(sink, "audio/mp4"))
        assertEquals(TakesFile.No(NoOriginal.NOT_ON_ITS_LIST), takes(sink, "video/webm"))
        assertEquals(TakesFile.No(NoOriginal.NOT_ON_ITS_LIST), takes(sink, "audio/flac"))
    }

    @Test
    fun `a renderer that takes anything, or says nothing, is given any kind of file by its own name`() {
        assertEquals(TakesFile.As("video/webm"), takes("http-get:*:audio/mpeg:*,http-get:*:*:*", "video/webm"))
        assertEquals(TakesFile.As("video/webm"), takes("http-get:*:video/*:*", "video/webm"))
        assertEquals(TakesFile.No(NoOriginal.NOT_ON_ITS_LIST), takes("http-get:*:video/*:*", "audio/mpeg"))
        assertEquals(TakesFile.As("audio/flac"), takes("", "audio/flac"))
        assertEquals("not asked yet", TakesFile.As("video/webm"), control().takes(FileKind("video/webm")))
    }

    @Test
    fun `a whole file keeps its own type, though the renderer lists a list of pieces too`() {
        val c = ready()
        val file = FileFacts(FileKind("video/mp4"), bytes = 10)

        c.load(CastLoad("http://phone/c/a/original.mp4", "video/mp4", "Film", 0, picture = true, file = file))

        assertEquals("object.item.videoItem" to "video/mp4", described(renderer))
    }

    @Test
    fun `what a sink lists decides whether it takes pictures, and an unreadable sink is no verdict`() {
        assertTrue(DlnaControl.takesPictures("http-get:*:application/x-mpegURL:*"))
        assertTrue(DlnaControl.takesPictures("http-get:*:audio/mpeg:*, http-get:*:video/x-matroska:*"))
        assertFalse(DlnaControl.takesPictures("http-get:*:audio/mpeg:*,http-get:*:audio/x-wav:*"))
        assertFalse(DlnaControl.takesPictures("http-get:*:audio/mpeg:*,http-get:*:audio/mpegurl:*"))
        assertTrue("anything", DlnaControl.takesPictures("http-get:*:*:*,http-get:*:audio/mpegurl:*"))
        assertTrue(DlnaControl.takesPictures(""))
    }

    private companion object {
        val ONE_LOAD = listOf("Stop", "GetTransportInfo", "SetAVTransportURI", "Play")
    }
}

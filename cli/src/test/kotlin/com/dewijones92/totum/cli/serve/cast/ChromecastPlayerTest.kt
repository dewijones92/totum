package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.cli.serve.targets.PlayRequest
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.domain.sending.Extra
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.Without
import com.dewijones92.totum.domain.toStillOrNull
import com.dewijones92.totum.playback.SoundSettings
import com.dewijones92.totum.playback.VolumeBoost
import com.dewijones92.totum.playback.cast.CastFormat
import com.dewijones92.totum.playback.cast.CastItem
import com.dewijones92.totum.playback.cast.SendingRecorder
import com.dewijones92.totum.playback.cast.control.CastReading
import com.dewijones92.totum.playback.cast.control.CastTrack
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.NextWay
import com.dewijones92.totum.playback.cast.control.Sounds
import com.dewijones92.totum.playback.cast.control.TakesFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import java.net.URL
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

class ChromecastPlayerTest {

    private val dir = Files.createTempDirectory("chromecast-player").toFile()
    private val port = TestPorts.free()
    private val control = FakeCastControl()
    private var now = 50_000L

    private fun streams(base: String? = "http://pi:$port") =
        PiStreams(ProcessedSound("ffmpeg-not-run") { null }, base, port)

    private fun player(streams: PiStreams = streams()) = ChromecastPlayer("LG TV", control, streams) { now }

    private fun request(
        url: String = "https://example.com/talk.mp3",
        sound: SoundSettings = SoundSettings(),
        picture: Boolean = false,
        startAtMs: Long = 0,
        still: Boolean = false,
    ) = PlayRequest(url, "10.0.0.5", sound, startAtMs, picture, "Talk", still = still)

    @Test
    fun `an item is loaded as the manifest the phone would build, at its own place, and the volume is left alone`() {
        player().play(request(startAtMs = 9_000))

        val load = control.loads.single()
        assertTrue(load.url, Regex("""http://pi:$port/c/[0-9a-f]{16}/manifest\.mpd""").matches(load.url))
        assertEquals("application/dash+xml", load.type)
        assertEquals("Talk", load.title)
        assertEquals(9_000L, load.startAtMs)
        assertEquals(listOf("stop"), control.calls)
    }

    private fun ChromecastPlayer.tellsOfAPicture(url: String, id: String = url, picture: Boolean = true): Boolean {
        play(request(url = url, picture = picture).copy(cast = CastItem(id, url, listening = !picture)))
        return this@ChromecastPlayerTest.control.loads.last().picture
    }

    private fun readingPlayer() =
        player(PiStreams(ProcessedSound(weights = { null }), "http://pi:$port", port, lookMs = 60_000))

    @Test
    fun `a device is told that a film is sent with its picture, and that a song and a film it only plays are not`() {
        val fixtures = CastFixtures()
        val film = fixtures.film("film.mp4", "libx264").path
        val song = fixtures.tone("song.wav", 8).path
        val player = readingPlayer()
        control.format = CastFormat.HLS

        assertTrue(player.tellsOfAPicture(film))
        assertFalse(player.tellsOfAPicture(song))
        assertFalse(player.tellsOfAPicture(film, picture = false))
        control.showsPictures = false
        assertFalse(player.tellsOfAPicture(film))
        player.stop()
    }

    @Test
    fun `over HLS the stream says whether it has a picture, and the name and the id only when it cannot be read`() {
        val fixtures = CastFixtures()
        val vp9 = fixtures.film("film.webm", "libvpx-vp9").path
        val episode = fixtures.tone("episode.wav", 8).copyTo(File(dir, "episode")).path
        val nobody = "http://127.0.0.1:${TestPorts.free()}"
        val player = readingPlayer()
        control.format = CastFormat.HLS

        assertTrue("plain HLS carries no VP9, so the file itself goes", player.tellsOfAPicture(vp9))
        assertTrue(control.loads.last().url, control.loads.last().url.endsWith("/original.webm"))
        assertFalse(player.tellsOfAPicture(episode))
        assertFalse("its id says film, but only sound is sent", player.tellsOfAPicture(episode, "jellyfin:42"))
        assertTrue(player.tellsOfAPicture("$nobody/film.mkv"))
        assertTrue(player.tellsOfAPicture("$nobody/stream", "jellyfin:42"))
        control.format = CastFormat.DASH
        assertTrue("DASH carries VP9", player.tellsOfAPicture(vp9))
        player.stop()
    }

    private val takesAll: (FileKind) -> TakesFile = { TakesFile.As(it.type) }

    @Test
    fun `a device that takes the file is given the film and the song as they are, whatever the sound settings`() {
        val fixtures = CastFixtures()
        val film = fixtures.film("film.webm", "libvpx-vp9")
        val song = fixtures.tone("song.wav", 8)
        val player = readingPlayer()
        control.format = CastFormat.HLS
        control.takesFiles = takesAll
        val sound = SoundSettings(boost = VolumeBoost.AUTO, skipSilence = true)

        player.play(request(url = film.path, sound = sound, picture = true, startAtMs = 2_000))
        player.play(request(url = song.path, sound = sound))

        val (first, second) = control.whole
        assertTrue(first.url, Regex("""http://pi:$port/c/[0-9a-f]{16}/original\.webm""").matches(first.url))
        assertEquals("video/webm" to 2_000L, first.contentType to first.startAtMs)
        val webm = FileKind("video/webm", "vp09", Sounds.OPUS)
        assertEquals(webm to film.length(), first.file?.let { it.kind to it.bytes })
        assertTrue(first.picture)
        assertEquals(FileKind("audio/wav") to song.length(), second.file?.let { it.kind to it.bytes })
        assertFalse(second.picture)
        player.stop()
    }

    @Test
    fun `a speaker goes on getting a podcast with its silences cut, and a TV gets the file`() {
        val podcast = CastFixtures().tone("podcast.wav", 8).path
        val streams = PiStreams(ProcessedSound(weights = { null }), "http://pi:$port", port, lookMs = 60_000)
        val player = player(streams)
        control.format = CastFormat.HLS
        control.takesFiles = takesAll
        val ask = request(url = podcast, sound = SoundSettings(boost = VolumeBoost.AUTO, skipSilence = true))
            .copy(cast = CastItem("podcast", podcast, listening = true))

        control.showsPictures = false
        val said = logged {
            player.play(ask)
            URL(control.whole.last().url.replace("http://pi:", "http://127.0.0.1:")).readText()
        }
        val speaker = control.whole.last()
        assertTrue(speaker.url, speaker.url.endsWith("/hls.m3u8"))
        assertNull(speaker.file)
        assertTrue(checkNotNull(streams.timelineFor("LG TV|podcast")).cutsSilences)
        assertTrue(said, said.lines().any { " ready: LG TV|podcast " in it && "boost=AUTO" in it })

        control.showsPictures = true
        player.play(ask)
        val tv = control.whole.last()
        assertTrue(tv.url, tv.url.endsWith("/original.wav"))
        assertNull(streams.timelineFor("LG TV|podcast"))
        player.stop()
    }

    @Test
    fun `a film whose original is refused goes on as it goes today, from the place asked for`() {
        val film = CastFixtures().film("film.mp4", "libx264").path
        val player = readingPlayer()
        control.format = CastFormat.HLS
        control.takesFiles = takesAll
        player.play(request(url = film, picture = true))

        val instead = (control.whole.single().ifRefused?.invoke(3_000) as NextWay.Go).what

        assertTrue(instead.url, instead.url.endsWith("/hls.m3u8"))
        assertEquals("application/vnd.apple.mpegurl" to 3_000L, instead.contentType to instead.startAtMs)
        assertTrue(instead.picture)
        player.stop()
    }

    @Test
    fun `the Pi says that the boost and the silences do not reach a TV with the original, until it goes the old way`() {
        val song = CastFixtures().tone("song.wav", 8).path
        var told = emptyList<Sending>()
        val player = readingPlayer()
        player.tellsWhatItSendsTo(SendingRecorder(Receiver("LG TV")) { told = it })
        control.format = CastFormat.HLS
        control.takesFiles = takesAll

        player.play(request(url = song, sound = SoundSettings(boost = VolumeBoost.AUTO, skipSilence = true)))
        assertEquals(listOf(Extra.BOOST, Extra.SILENCE_SKIPPING), told.last().without.map { it.extra })

        assertTrue(control.whole.single().ifRefused?.invoke(0) is NextWay.Go)
        assertEquals(emptyList<Without>(), told.last().without)
        assertEquals(Reason.REFUSED, told.last().tried.single().why.reason)

        player.play(request(url = song))
        assertEquals("nothing is switched on", emptyList<Without>(), told.last().without)
        player.stop()
    }

    @Test
    fun `an original refused after the player was stopped goes no other way`() {
        val film = CastFixtures().film("film.mp4", "libx264").path
        val streams = streams()
        val player = player(streams)
        control.format = CastFormat.HLS
        control.takesFiles = takesAll
        player.play(request(url = film, picture = true))
        player.stop()

        assertTrue(control.whole.single().ifRefused?.invoke(0) is NextWay.Over)
    }

    @Test
    fun `a Chromecast goes on getting its manifest`() {
        val film = CastFixtures().film("film.mp4", "libx264").path
        val player = readingPlayer()
        control.takesFiles = takesAll

        player.play(request(url = film, picture = true))

        assertTrue(control.loads.single().url.endsWith("/manifest.mpd"))
        player.stop()
    }

    @Test
    fun `a film that is slow to open holds up neither its start nor a stop, and its name says what it is`() {
        control.format = CastFormat.HLS
        val streams = PiStreams(ProcessedSound(weights = { null }), "http://pi:$port", port, lookMs = 200)
        val player = player(streams)
        ServerSocket(0).use { silent ->
            val film = "http://127.0.0.1:${silent.localPort}/film.mkv"

            val told = CompletableFuture.supplyAsync { player.tellsOfAPicture(film).also { player.stop() } }

            assertTrue(told.get(10, TimeUnit.SECONDS))
        }
    }

    @Test
    fun `a photo is loaded as it comes, as an image, with no manifest and no start place`() {
        control.showsStills = true

        player().play(
            request(
                url = "http://192.168.1.20:8890/p/0123456789abcdef/media.jpg",
                picture = true,
                startAtMs = 9_000,
                still = true
            )
        )

        val load = control.loads.single()
        assertEquals("http://192.168.1.20:8890/p/0123456789abcdef/media.jpg", load.url)
        assertEquals("image/jpeg", load.type)
        assertEquals(0L, load.startAtMs)
    }

    @Test
    fun `a device that cannot show a photo refuses one with a reason, and takes a song as usual`() {
        control.showsStills = false
        val p = player()
        val photo = checkNotNull(
            com.dewijones92.totum.domain.PhoneMediaEntry(
                com.dewijones92.totum.domain.PhoneMediaKind.PHOTO,
                com.dewijones92.totum.domain.PhoneMediaIds.keyOf("3", "/DCIM/c.jpg"),
                "c",
                "/DCIM/c.jpg",
                "content://x",
            ).toStillOrNull("/cache/c.jpg"),
        )

        assertEquals(com.dewijones92.totum.data.targets.StillPictures.NO_STILLS, p.refuses(photo))
        control.showsStills = true
        assertNull(p.refuses(photo))
    }

    @Test
    fun `a control that takes HLS is given the HLS playlist of the same processed sound, with the mime it declares`() {
        control.format = CastFormat.HLS

        player().play(request(startAtMs = 4_000))

        val load = control.loads.single()
        assertTrue(load.url, Regex("""http://pi:$port/c/[0-9a-f]{16}/hls\.m3u8""").matches(load.url))
        assertEquals("application/vnd.apple.mpegurl", load.type)
        assertEquals(4_000L, load.startAtMs)
        assertNull(player().notice)
    }

    private fun logged(block: () -> Unit): String {
        val lines = CopyOnWriteArrayList<String>()
        Diag.sink = Diag.Sink { _, _, message, _ -> lines += message }
        try {
            block()
        } finally {
            Diag.sink = Diag.Sink { _, _, _, _ -> }
        }
        return lines.joinToString("\n")
    }

    @Test
    fun `an item with a picture on a device that takes sound only says so and is given the sound alone`() {
        control.format = CastFormat.HLS
        control.showsPictures = false
        val p = player()

        val text = logged { p.play(request(url = "https://example.com/film.mp4", picture = true)) }

        assertTrue(p.notice.toString(), p.notice!!.startsWith("🔈 LG TV plays the sound of this;"))
        assertTrue(text, text.contains("picture because listening (the picture is off by choice)"))
        assertTrue(control.loads.single().url.endsWith("hls.m3u8"))
    }

    private val soundOnly = "🔈 LG TV plays the sound of this; it lists no video format it takes"

    /** The device fetches the list of what it was sent, or a [part] of it. */
    private fun fetches(streams: PiStreams, part: String? = null): Int {
        val list = "http://127.0.0.1:${streams.start()}/c/" + control.loads.last().url.substringAfter("/c/")
        return fetch(part?.let { "${list.substringBeforeLast('/')}/$it" } ?: list).status
    }

    private fun ChromecastPlayer.sends(streams: PiStreams, url: String, picture: Boolean = true): Int {
        play(request(url = url, picture = picture).copy(cast = CastItem(url, url, durationMs = 4_000)))
        val before = notice
        return fetches(streams).also { assertEquals("fetching changes nothing in what is said", before, notice) }
    }

    @Test
    fun `that only the sound plays is said for as long as that is so`() {
        val fixtures = CastFixtures()
        val film = fixtures.film("reel.mp4", "libx264").path
        val song = fixtures.tone("song.wav", 8).path
        val streams = PiStreams(ProcessedSound(weights = { null }), "http://pi:$port", port, lookMs = 60_000)
        val p = player(streams)
        control.format = CastFormat.HLS
        control.showsPictures = false

        assertEquals(200, p.sends(streams, film))
        assertEquals("the device fetches it", soundOnly, p.notice)
        assertEquals(200, p.sends(streams, film, picture = false))
        assertNull("the sound alone was asked for", p.notice)
        p.sends(streams, film)
        assertEquals(200, p.sends(streams, song))
        assertNull("another item", p.notice)
        p.sends(streams, film)
        p.stop()
        assertNull("nothing plays", p.notice)
    }

    @Test
    fun `a trouble that is over does not bring back what was said of the item before`() {
        val song = CastFixtures().tone("song.wav", 8).path
        val streams = PiStreams(ProcessedSound(weights = { null }), "http://pi:$port", port, lookMs = 60_000)
        val p = player(streams)
        val ended = CopyOnWriteArrayList<Boolean>()
        p.onEnded = { ended += it }
        control.showsPictures = false
        val gone = "http://127.0.0.1:${TestPorts.free()}/reel.mp4"

        assertEquals(200, p.sends(streams, gone))
        assertEquals(soundOnly, p.notice)
        assertEquals(502, fetches(streams, "audio/0.m4s"))
        waitUntil("the player to end the item as failed") { ended.isNotEmpty() }
        assertTrue(p.notice.orEmpty(), p.notice.orEmpty().startsWith("❌ LG TV could not play it:"))
        assertEquals(200, p.sends(streams, song))

        assertNull(p.notice)
        p.stop()
    }

    @Test
    fun `a device that takes pictures, over HLS or DASH, is told nothing and is offered the picture`() {
        control.format = CastFormat.HLS
        val p = player()
        val over = logged { p.play(request(url = "https://example.com/film.mp4", picture = true)) }
        control.format = CastFormat.DASH
        val q = player()
        val dash = logged { q.play(request(url = "https://example.com/film.mp4", picture = true)) }

        assertNull(p.notice)
        assertNull(q.notice)
        assertTrue(over, over.contains("picture because the file name says video"))
        assertTrue(dash, dash.contains("picture because the file name says video"))
        assertTrue(control.loads.first().url.endsWith("hls.m3u8"))
        assertTrue(control.loads.last().url.endsWith("manifest.mpd"))
    }

    @Test
    fun `a sound file the deck could not rule a picture out of is not said to have lost one`() {
        control.format = CastFormat.HLS
        val p = player()

        p.play(request(url = "/sounds/tone.mp3", picture = true))

        assertNull(p.notice)
    }

    @Test
    fun `with no sound server configured a boosted item plays as it comes`() {
        player(streams(base = null)).play(request(sound = SoundSettings(boost = VolumeBoost.AUTO), startAtMs = 3_000))

        val load = control.loads.single()
        assertEquals("https://example.com/talk.mp3", load.url)
        assertEquals(3_000L, load.startAtMs)
    }

    @Test
    fun `a browser is not given a stream's own address when it carries a key, the item fails instead`() {
        control.keepsAddressesPrivate = true
        val jellyfin = "http://jf:8096/Videos/a/stream?static=true&api_key=SECRETKEY"

        val failure = runCatching { player(streams(base = null)).play(request(url = jellyfin, picture = true)) }
            .exceptionOrNull()

        assertTrue("should have refused", failure is IllegalStateException)
        assertFalse(failure?.message.orEmpty(), failure?.message.orEmpty().contains("SECRETKEY"))
        assertTrue("nothing was sent to the browser", control.loads.isEmpty())
    }

    @Test
    fun `a TV, which is on the home network, is still given the address as it comes`() {
        val jellyfin = "http://jf:8096/Videos/a/stream?static=true&api_key=SECRETKEY"

        player(streams(base = null)).play(request(url = jellyfin, picture = true))

        assertEquals(jellyfin, control.loads.single().url)
    }

    @Test
    fun `a browser is given a plain address with no key as it comes`() {
        control.keepsAddressesPrivate = true

        player(streams(base = null)).play(request(url = "https://example.com/talk.mp3"))

        assertEquals("https://example.com/talk.mp3", control.loads.single().url)
    }

    @Test
    fun `stopping stops the TV and withdraws the relay it was given`() {
        val streams = streams()
        val p = player(streams)
        p.play(request(url = youtube, picture = true))
        assertEquals(1, streams.relayed)

        p.stop()

        assertEquals("stop", control.calls.last())
        assertEquals(0, streams.relayed)
        assertNull(p.durationMs)
    }

    @Test
    fun `unprocessed positions are the TV's own and its duration is read`() {
        val p = player()
        p.play(request())
        control.reading = CastReading(positionMs = 4_000, durationMs = 30_000, playing = false, atMs = now - 9_000)

        assertEquals(4_000L, p.positionMs)
        assertEquals(30_000L, p.durationMs)
    }

    @Test
    fun `a live manifest marks the player live until it stops`() {
        val p = player()
        assertFalse(p.live)

        p.play(request().copy(cast = CastItem("radio", "http://127.0.0.1:9/live/abc.mpd")))
        assertTrue(p.live)

        p.stop()
        assertFalse(p.live)
    }

    @Test
    fun `handing the target back asks the TV to quit what Totum launched`() = runBlocking {
        CastLink("tv.local", control).release()

        assertEquals(listOf("release"), control.calls)
    }

    @Test
    fun `pause, seek and volume go straight to the TV`() {
        val p = player()

        p.pause(true)
        p.seek(7_000)
        p.volume(25)

        assertEquals(listOf("pause=true", "seek=7000", "volume=25"), control.calls)
    }

    private val youtube = "https://rr1---sn-aaa.googlevideo.com/videoplayback?expire=1&mime=video%2Fmp4&clen=1000"

    @Test
    fun `a YouTube picture is loaded from the Pi's own relay, which fetches it in ranges, not from YouTube`() {
        val p = player()

        p.play(request(url = youtube, picture = true, startAtMs = 4_000))

        val load = control.loads.single()
        assertTrue(load.url, Regex("""http://pi:$port/y/[0-9a-f]{32}\.mp4""").matches(load.url))
        assertEquals("video/mp4", load.type)
        assertEquals(4_000L, load.startAtMs)
    }

    @Test
    fun `a YouTube sound is a manifest of processed segments read from the Pi's relay, withdrawn on stop`() {
        val streams = streams()
        val p = player(streams)

        p.play(request(url = youtube.replace("video%2Fmp4", "audio%2Fmp4")))

        val load = control.loads.single()
        assertTrue(load.url, Regex("""http://pi:$port/c/[0-9a-f]{16}/manifest\.mpd""").matches(load.url))
        assertEquals("application/dash+xml", load.type)
        assertEquals(1, streams.relayed)

        p.stop()

        assertEquals(0, streams.relayed)
    }

    @Test
    fun `with no address the TV can reach, a YouTube address is given as it is`() {
        player(streams(base = null)).play(request(url = youtube, picture = true))

        assertEquals(youtube, control.loads.single().url)
    }

    @Test
    fun `the volume shown is the TV's own, and unknown until it says`() {
        val p = player()
        assertNull(p.volumePercent)

        control.deviceVolume = 1

        assertEquals(1, p.volumePercent)
    }

    @Test
    fun `a play of any kind of item leaves the TV's volume alone`() {
        val file = File(dir, "episode.mkv").apply { writeBytes(ByteArray(10)) }
        val p = player()

        p.play(request(sound = SoundSettings(boost = VolumeBoost.AUTO)))
        p.play(request(url = file.path, picture = true))
        p.play(request(url = "https://r.googlevideo.com/p?mime=video%2Fmp4", picture = true))

        assertEquals(3, control.loads.size)
        assertTrue(control.calls.toString(), control.calls.none { it.startsWith("volume") })
    }

    @Test
    fun `a start the device missed is said with its place, until the next jump`() {
        val p = player()
        p.play(request(startAtMs = 300_000))

        control.onStartMissed(300_000)

        assertEquals("⚠️ LG TV started this from the beginning, it did not go to 5:00", p.notice)
        p.seek(300_000)
        assertNull(p.notice)
    }

    @Test
    fun `a missed start is said before only the sound, outlives a good fetch, and a jump removes no more than that`() {
        val film = CastFixtures().film("reel.mp4", "libx264").path
        val streams = PiStreams(ProcessedSound(weights = { null }), "http://pi:$port", port, lookMs = 60_000)
        val p = player(streams)
        control.format = CastFormat.HLS
        control.showsPictures = false
        p.sends(streams, film)

        control.onStartMissed(300_000)
        val missed = "⚠️ LG TV started this from the beginning, it did not go to 5:00"
        assertEquals(missed, p.notice)
        assertEquals(200, fetches(streams))
        assertEquals("the device fetches on", missed, p.notice)
        p.seek(300_000)
        assertEquals(soundOnly, p.notice)
        control.onStartMissed(300_000)
        p.stop()
        assertNull("nothing plays", p.notice)
    }

    @Test
    fun `the ended callback is the control's`() {
        val p = player()
        var failedSeen: Boolean? = null

        p.onEnded = { failedSeen = it }
        control.onEnded(true)

        assertEquals(true, failedSeen)
    }

    private fun waitUntil(what: String, ready: () -> Boolean) {
        val until = System.currentTimeMillis() + WAIT_MS
        while (!ready() && System.currentTimeMillis() < until) Thread.sleep(POLL_MS)
        assertTrue("timed out waiting for $what", ready())
    }

    @Test
    fun `a source the Pi cannot reach ends the item as failed with the reason, so the deck marks it and moves on`() {
        val closedPort = TestPorts.free()
        val sourceUrl = "http://127.0.0.1:$closedPort/film.mp4"
        val ended = java.util.concurrent.CopyOnWriteArrayList<Boolean>()
        val streams = streams()
        val p = player(streams)
        p.onEnded = { ended += it }
        p.play(
            request(url = sourceUrl, picture = true)
                .copy(cast = CastItem("film", sourceUrl, durationMs = 4_000)),
        )
        // The port the server really got: [port] was only free when it was picked, and may be taken by now.
        val manifest = control.loads.single().url.replace("http://pi:$port", "http://127.0.0.1:${streams.start()}")

        val status = fetch(manifest).status

        waitUntil("the player to end the item as failed") { ended.isNotEmpty() }
        assertEquals(502, status)
        assertEquals(listOf(true), ended.toList())
        val why = p.failure.orEmpty()
        assertTrue(why, why.contains("127.0.0.1:$closedPort") && why.contains("could not be reached"))
        assertTrue(why, why.contains("the connection was refused"))
        assertTrue("an unreachable source is flagged for the deck's brake", p.sourceUnreachable)
        assertTrue(control.calls.toString(), control.calls.last() == "stop")
        assertTrue(p.notice.orEmpty(), p.notice.orEmpty().startsWith("❌ LG TV could not play it:"))
    }

    @Test
    fun `the content type comes from the address's own mime, else its extension, else picture or not`() {
        assertEquals("audio/aac", contentTypeOf("http://pi/s/x.aac", picture = false, processed = true))
        assertEquals("video/webm", contentTypeOf("https://r.googlevideo.com/p?mime=video%2Fwebm&x=1", true, false))
        assertEquals("audio/mpeg", contentTypeOf("https://a/b.MP3?x=1", false, false))
        assertEquals("audio/mp4", contentTypeOf("https://a/b.m4a", false, false))
        assertEquals("audio/ogg", contentTypeOf("https://a/b.opus", false, false))
        assertEquals("video/webm", contentTypeOf("https://a/b.webm", true, false))
        assertEquals("audio/webm", contentTypeOf("https://a/b.webm", false, false))
        assertEquals("video/mp4", contentTypeOf("https://a/stream", true, false))
        assertEquals("audio/mpeg", contentTypeOf("https://a/stream", false, false))
    }

    @Test
    fun `configured casts become targets named and typed from their names`() = runBlocking {
        val known = knownCastsFrom("LG TV=192.168.0.10; Chromecast Ultra = 192.168.0.11;;broken;=x;y=")
        val found = CastDeviceSource(knownDevicesFrom(known, emptyList(), emptyList()), streams()).find(fresh = false)

        assertEquals(listOf("lg-tv", "chromecast-ultra"), found.map { it.target.id })
        assertEquals(listOf(TargetKind.TV, TargetKind.CHROMECAST), found.map { it.target.kind })
        assertEquals(listOf("LG TV", "Chromecast Ultra"), found.map { it.target.label })
        assertEquals(emptyList<KnownCasts>(), knownCastsFrom(null))
    }

    @Test
    fun `a cast link is its host when the TV answers and nothing when it does not`() = runBlocking {
        assertEquals("192.168.0.10", CastLink("192.168.0.10", control).connect())
        control.reachable = false
        assertNull(CastLink("192.168.0.10", control).connect())
        assertFalse(control.reachable)
    }

    private val english = CastTrack(1, "en", "English")
    private val welsh = CastTrack(2, "cy", "Cymraeg")

    private fun captioned(wanted: String?, vararg tracks: CastTrack): ChromecastPlayer {
        val p = player()
        p.showCaptions(wanted)
        p.play(request(picture = true))
        control.calls.clear()
        control.captionTracks = tracks.toList()
        control.onTracks()
        return p
    }

    @Test
    fun `tracks the receiver lists after the load are matched to the wanted language and switched on`() {
        captioned("en", english, welsh)

        assertEquals(listOf("captions=1"), control.calls)
    }

    @Test
    fun `a regional wanted language falls back to the same language, and another language is chosen when asked`() {
        captioned("en-GB", welsh, english)
        assertEquals(listOf("captions=1"), control.calls)

        control.calls.clear()
        control.activeCaption = 1
        player().also { it.showCaptions("cy") }
        assertEquals(listOf("captions=2"), control.calls)
    }

    @Test
    fun `of two codes for one language the one that was picked is switched on`() {
        captioned("en", CastTrack(1, "eng", "English"), CastTrack(2, "en", "English"))

        assertEquals(listOf("captions=2"), control.calls)
    }

    @Test
    fun `captions asked for off are switched off when one shows, and nothing is sent when none does`() {
        control.activeCaption = 1
        val p = captioned(null, english, welsh)
        assertEquals(listOf("captions=null"), control.calls)

        control.calls.clear()
        control.activeCaption = null
        p.showCaptions(null)
        assertEquals(emptyList<String>(), control.calls)
    }

    @Test
    fun `the right track already showing sends nothing, and a language nobody offers switches captions off`() {
        control.activeCaption = 1
        captioned("en", english, welsh)
        assertEquals(emptyList<String>(), control.calls)

        control.calls.clear()
        control.captionTracks = listOf(english, welsh)
        control.activeCaption = 1
        player().showCaptions("fr")
        assertEquals(listOf("captions=null"), control.calls)
    }

    @Test
    fun `before any track is listed nothing is sent, and the offer and what shows are the receiver's own words`() {
        val p = player()

        p.showCaptions("en")

        assertEquals(emptyList<String>(), control.calls)
        assertEquals(emptyList<String>(), p.captionsOffered)
        control.captionTracks = listOf(english, welsh, CastTrack(3, "en", "English (CC)"))
        control.activeCaption = 2
        assertEquals(listOf("en", "cy"), p.captionsOffered)
        assertEquals("cy", p.captionsShown)
    }

    private companion object {
        const val WAIT_MS = 5_000L
        const val POLL_MS = 20L
    }
}

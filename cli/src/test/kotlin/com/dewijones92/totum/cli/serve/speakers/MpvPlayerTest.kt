package com.dewijones92.totum.cli.serve.speakers

import com.dewijones92.totum.cli.serve.relay.SoundCut
import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.cli.serve.targets.PlayRequest
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.playback.VolumeBoost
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
import java.util.concurrent.TimeUnit

class MpvPlayerTest {

    private val dir = Files.createTempDirectory("mpv-test").toFile()
    private val ended = CopyOnWriteArrayList<Boolean>()
    private val latch = CountDownLatch(1)
    private var player: MpvPlayer? = null

    @After
    fun stop() {
        player?.stop()
    }

    private fun script(name: String, body: String): String =
        File(dir, name).apply {
            writeText("#!/bin/sh\n$body\n")
            setExecutable(true)
        }.path

    private fun argv(name: String): List<String> {
        waitFor { File(dir, name).isFile && File(dir, name).length() > 0 }
        return File(dir, name).readLines()
    }

    private fun waitFor(condition: () -> Boolean) {
        repeat(WAIT_TICKS) { if (!condition()) Thread.sleep(TICK_MS) }
    }

    private fun mpv(
        body: String,
        ffmpeg: String? = null,
        locally: (String, String) -> String = { _, url -> url },
        lengthMsOf: (String) -> Long? = { null },
        exitObserved: () -> Unit = {},
        doneWith: (String) -> SoundCut? = { null },
    ): MpvPlayer {
        val processed = ffmpeg?.let { ProcessedSound(it) { null } } ?: ProcessedSound("ffmpeg-not-used") { null }
        return MpvPlayer(
            "bar",
            dir,
            script("mpv.sh", body),
            processed,
            locally,
            lengthMsOf,
            exitObserved = exitObserved,
            doneWith = doneWith,
        ).also {
            it.onEnded = { failed ->
                ended += failed
                latch.countDown()
            }
            player = it
        }
    }

    private fun request(
        url: String = "https://example.com/talk.mp3",
        sound: SoundSettings = SoundSettings(),
        startAtMs: Long = 0,
    ) = PlayRequest(url, "bluez_output.AA_BB.1", sound, startAtMs, picture = false, title = "Talk")

    @Test
    fun `an unprocessed item is played straight from its address, starting where it was`() {
        val p = mpv("""printf '%s\n' "${'$'}@" > "${dir.path}/argv.txt"""")

        p.play(request(startAtMs = 12_500))

        val args = argv("argv.txt")
        assertTrue(args.toString(), args.containsAll(listOf("--no-video", "--no-input-terminal", "--idle=no")))
        assertTrue(args.contains("--audio-device=pulse/bluez_output.AA_BB.1"))
        assertFalse(args.toString(), args.any { it.startsWith("--volume") })
        assertTrue(args.contains("--input-ipc-server=${dir.path}/mpv-bar.sock"))
        assertTrue(args.contains("--start=12.5"))
        assertEquals(listOf("--", "https://example.com/talk.mp3"), args.takeLast(2))
        assertFalse(args.any { it.startsWith("--demuxer") })
    }

    @Test
    fun `a volume chosen from the phone is kept for the next item, and none is ever invented`() {
        val p = mpv("""printf '%s\n' "${'$'}@" > "${dir.path}/argv-${'$'}(date +%s%N).txt"; sleep 5""")

        p.play(request())
        waitFor { dir.listFiles { f -> f.name.startsWith("argv-") }?.size == 1 }
        p.volume(30)
        p.play(request(url = "https://example.com/two.mp3"))

        waitFor { dir.listFiles { f -> f.name.startsWith("argv-") }?.size == 2 }
        val runs = dir.listFiles { f -> f.name.startsWith("argv-") }!!.sortedBy { it.name }.map { it.readLines() }
        assertFalse(runs.first().toString(), runs.first().any { it.startsWith("--volume") })
        assertTrue(runs.last().toString(), runs.last().contains("--volume=30"))
        assertEquals(30, p.volumePercent)
    }

    @Test
    fun `a player slow to leave is killed soon, and is gone before the next one starts`() {
        val p = mpv(
            """
            trap '' TERM
            for f in "${dir.path}"/pid-*; do
              [ -e "${'$'}f" ] && kill -0 "${'$'}{f##*pid-}" 2>/dev/null && echo both > "${dir.path}/overlap"
            done
            : > "${dir.path}/pid-${'$'}${'$'}"
            while :; do sleep 0.1; done
            """.trimIndent(),
        )
        val started = { dir.listFiles { f -> f.name.startsWith("pid-") }.orEmpty().size }
        p.play(request())
        waitFor { started() == 1 }

        val askedAt = System.nanoTime()
        p.play(request(url = "https://example.com/two.mp3"))
        val tookMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - askedAt)

        waitFor { started() == 2 }
        assertEquals(2, started())
        assertFalse("two players were alive at once", File(dir, "overlap").exists())
        assertTrue("the switch took ${tookMs}ms", tookMs < SLOW_SWITCH_MS)
    }

    @Test
    fun `a fade starts from mpv's own volume when none was chosen, and from the chosen one after`() {
        val p = mpv("sleep 5")

        assertNull(p.volumePercent)
        assertEquals(100, p.fadeBasePercent)
        p.volume(30)
        assertEquals(30, p.fadeBasePercent)
    }

    @Test
    fun `mpv is given the address the Pi relays a stream at, and the item's own address is not used`() {
        val p = mpv(
            """printf '%s\n' "${'$'}@" > "${dir.path}/argv.txt"""",
            locally = { label, _ -> "http://127.0.0.1:8771/y/$label.mp4" },
        )

        p.play(request(url = "https://r.googlevideo.com/videoplayback?clen=1"))

        val args = argv("argv.txt")
        assertEquals(listOf("--", "http://127.0.0.1:8771/y/bar.mp4"), args.takeLast(2))
        assertFalse(args.toString(), args.any { it.contains("googlevideo") })
    }

    @Test
    fun `a boosted item is decoded by ffmpeg from the relayed address too`() {
        val ffmpeg = script(
            "ffmpeg.sh",
            """printf '%s\n' "${'$'}@" > "${dir.path}/ffmpeg-argv.txt"; head -c 96000 /dev/zero"""
        )
        val p = mpv(
            """cat > /dev/null""",
            ffmpeg,
            locally = { _, _ -> "http://127.0.0.1:8771/y/relayed.mp4" },
        )

        p.play(
            request(
                url = "https://r.googlevideo.com/videoplayback?clen=1",
                sound = SoundSettings(boost = VolumeBoost.AUTO)
            )
        )

        val args = argv("ffmpeg-argv.txt")
        assertEquals("http://127.0.0.1:8771/y/relayed.mp4", args[args.indexOf("-i") + 1])
    }

    @Test
    fun `an address that begins with a dash cannot be read as an option`() {
        val p = mpv("""printf '%s\n' "${'$'}@" > "${dir.path}/argv.txt"""")

        p.play(request(url = "--script=/tmp/evil.lua"))

        val args = argv("argv.txt")
        assertEquals(listOf("--", "--script=/tmp/evil.lua"), args.takeLast(2))
        assertEquals(1, args.count { it == "--script=/tmp/evil.lua" })
    }

    @Test
    fun `a boosted item is decoded by ffmpeg from where it was and fed to mpv as raw 48 kHz stereo`() {
        val ffmpeg = script(
            "ffmpeg.sh",
            """printf '%s\n' "${'$'}@" > "${dir.path}/ffmpeg-argv.txt"; head -c 96000 /dev/zero""",
        )
        val p = mpv(
            """printf '%s\n' "${'$'}@" > "${dir.path}/argv.txt"; cat > "${dir.path}/stdin.bin"""",
            ffmpeg,
        )

        p.play(request(sound = SoundSettings(boost = VolumeBoost.AUTO), startAtMs = 12_500))

        val args = argv("argv.txt")
        assertEquals(
            listOf(
                "--demuxer=rawaudio",
                "--demuxer-rawaudio-format=s16le",
                "--demuxer-rawaudio-rate=48000",
                "--demuxer-rawaudio-channels=2",
                "-",
            ),
            args.takeLast(5),
        )
        assertFalse(args.any { it.startsWith("--start") })
        val decode = argv("ffmpeg-argv.txt")
        val from = decode.indexOf("-ss")
        assertEquals(listOf("-ss", "12.500", "-i", "https://example.com/talk.mp3"), decode.slice(from..from + 3))
        assertTrue(latch.await(WAIT_S, TimeUnit.SECONDS))
        assertTrue("mpv was fed the processed sound", File(dir, "stdin.bin").length() > 0)
        assertEquals(0L, File(dir, "stdin.bin").length() % 4)
    }

    @Test
    fun `mpv finishing cleanly is an item that ended, not one that failed`() {
        val p = mpv("exit 0")

        p.play(request())

        assertTrue(latch.await(WAIT_S, TimeUnit.SECONDS))
        assertEquals(listOf(false), ended.toList())
    }

    @Test
    fun `a sound the relay cut short has failed, and counts as cut short only when something was heard`() {
        listOf(true, false).forEach { heard ->
            val over = CountDownLatch(1)
            val p = mpv("exit 0", doneWith = { SoundCut("it broke off", heard) })
            p.onEnded = { failed ->
                ended += failed
                over.countDown()
            }

            p.play(request())

            assertTrue(over.await(5, TimeUnit.SECONDS))
            assertEquals("it broke off", p.failure)
            assertEquals("heard=$heard", heard, p.soundCutShort)
        }
        assertEquals(listOf(true, true), ended)
    }

    @Test
    fun `mpv failing is reported as a failure`() {
        val p = mpv("""echo "could not open https://jf/stream?api_key=SECRET123&x=1"; exit 3""")

        p.play(request())

        assertTrue(latch.await(WAIT_S, TimeUnit.SECONDS))
        assertEquals(listOf(true), ended.toList())
        assertTrue(File(dir, "mpv-bar.log").readText().contains("could not open"))
    }

    @Test
    fun `a failure says what mpv ended with, and carries no key from its log`() {
        val p = mpv("""echo "could not open https://jf/stream?api_key=SECRET123&x=1"; exit 2""")

        p.play(request())

        assertTrue(latch.await(WAIT_S, TimeUnit.SECONDS))
        val said = p.failure.orEmpty()
        assertTrue(said, said.contains("exited with code 2"))
        assertFalse(said, said.contains("SECRET123"))
    }

    @Test
    fun `mpv failing to open the audio output says so, and any other failure does not`() {
        val p = mpv(
            """echo "[ao] Failed to initialize audio driver 'pulse'"; """ +
                """echo "This audio driver/device was forced with the --audio-device option."; exit 2"""
        )
        p.play(request())
        assertTrue(latch.await(WAIT_S, TimeUnit.SECONDS))
        assertTrue(p.audioOutputFailed)

        val other = mpv("""echo "could not open https://jf/stream"; exit 2""")
        assertFalse(other.audioOutputFailed)
        other.play(request())
        waitFor { other.failure != null }
        assertFalse(other.audioOutputFailed)
    }

    @Test
    fun `mpv prints its warnings and errors, and what it said is in the failure`() {
        val p = mpv("""echo "[ffmpeg/demuxer] dash: Error when loading first fragment"; exit 2""")

        p.play(request())

        assertTrue(latch.await(WAIT_S, TimeUnit.SECONDS))
        val said = p.failure.orEmpty()
        assertTrue(said, said.contains("exited with code 2"))
        assertTrue(said, said.contains("Error when loading first fragment"))
    }

    @Test
    fun `mpv is told to say warnings and errors and nothing else, and to read no keys`() {
        val p = mpv("""printf '%s\n' "${'$'}@" > "${dir.path}/argv.txt"""")

        p.play(request())

        val args = argv("argv.txt")
        assertTrue(
            args.toString(),
            args.containsAll(listOf("--no-input-terminal", "--msg-level=all=warn", "--term-status-msg="))
        )
        assertFalse(args.toString(), args.contains("--no-terminal"))
    }

    @Test
    fun `a live stream is played from its live edge, not from a start offset`() {
        val p = mpv(
            """printf '%s\n' "${'$'}@" > "${dir.path}/argv.txt"""",
            locally = { _, _ -> "https://manifest.googlevideo.com/api/manifest/hls_playlist/x/index.m3u8" },
        )

        p.play(request(url = "http://127.0.0.1:8771/live/Dx5qFachd3A.mpd", startAtMs = 5_000))

        val args = argv("argv.txt")
        assertFalse(args.toString(), args.any { it.startsWith("--start") })
        assertEquals(
            listOf("--", "https://manifest.googlevideo.com/api/manifest/hls_playlist/x/index.m3u8"),
            args.takeLast(2),
        )
    }

    @Test
    fun `an internet radio address with no file name is played straight, with no relay and no processing`() {
        val radio = "https://ice1.somafm.com/sonicuniverse-128-mp3"
        val p = mpv("""printf '%s\n' "${'$'}@" > "${dir.path}/argv.txt"""")

        p.play(request(url = radio))

        val args = argv("argv.txt")
        assertEquals(listOf("--", radio), args.takeLast(2))
        assertTrue(args.toString(), args.contains("--audio-device=pulse/bluez_output.AA_BB.1"))
        assertFalse(args.toString(), args.any { it.startsWith("--demuxer") || it.startsWith("--volume") })
    }

    @Test
    fun `stopping kills mpv and does not count as the item ending`() {
        val p = mpv("sleep 30")
        p.play(request())

        p.stop()
        Thread.sleep(SETTLE_MS)

        assertTrue("a stopped player reports nothing: ${ended.toList()}", ended.isEmpty())
    }

    @Test
    fun `starting another item replaces the first without reporting it as finished`() {
        val p = mpv("""printf '%s\n' "${'$'}@" > "${dir.path}/argv-${'$'}${'$'}.txt"; sleep 30""")

        p.play(request(url = "https://example.com/one.mp3"))
        waitFor { dir.listFiles { f -> f.name.startsWith("argv-") }?.isNotEmpty() == true }
        p.play(request(url = "https://example.com/two.mp3"))
        waitFor { dir.listFiles { f -> f.name.startsWith("argv-") }?.size == 2 }

        val lasts = dir.listFiles { f -> f.name.startsWith("argv-") }!!.map { it.readLines().last() }.toSet()
        assertEquals(setOf("https://example.com/one.mp3", "https://example.com/two.mp3"), lasts)
        assertTrue(ended.toList().toString(), ended.isEmpty())
    }

    @Test
    fun `an end seen just as the next item starts does not take the new item's player with it`() {
        val seen = CountDownLatch(1)
        val release = CountDownLatch(1)
        val marker = "${dir.path}/second"
        val body = """if [ -f "$marker" ]; then echo ${'$'}${'$'} > "$marker.pid"; exec sleep 30; """ +
            """else touch "$marker"; exit 0; fi"""
        val p = mpv(body, exitObserved = {
            seen.countDown()
            release.await(WAIT_S, TimeUnit.SECONDS)
        })
        p.play(request(url = "https://example.com/one.mp3"))
        assertTrue(seen.await(WAIT_S, TimeUnit.SECONDS))

        val starting = Thread { p.play(request(url = "https://example.com/two.mp3")) }.also { it.start() }
        Thread.sleep(SETTLE_MS)
        release.countDown()
        starting.join(WAIT_S * 1_000)
        waitFor { File(dir, "second.pid").isFile && File(dir, "second.pid").length() > 0 }
        waitFor { latch.count == 0L }
        val second = File(dir, "second.pid").readText().trim().toLong()
        assertTrue("the second item is running", ProcessHandle.of(second).map { it.isAlive }.orElse(false))

        p.stop()
        waitFor { !ProcessHandle.of(second).map { it.isAlive }.orElse(false) }

        assertFalse("stop reaches the second item", ProcessHandle.of(second).map { it.isAlive }.orElse(false))
        assertEquals(listOf(false), ended.toList())
    }

    @Test
    fun `with no running mpv there is no position or duration and controls do nothing`() {
        val p = mpv("exit 0")

        p.pause(true)
        p.seek(5_000)
        p.volume(10)

        assertNull(p.positionMs)
        assertNull(p.durationMs)
    }

    private companion object {
        const val WAIT_S = 10L
        const val WAIT_TICKS = 200
        const val TICK_MS = 50L
        const val SETTLE_MS = 400L
        const val SLOW_SWITCH_MS = 1_800L
    }

    @Test
    fun `a processed item reports its source's length, which mpv cannot see through the pipeline`() {
        val ffmpeg = script("ffmpeg.sh", "sleep 5")
        val asked = CopyOnWriteArrayList<String>()
        val p = mpv(
            "sleep 5",
            ffmpeg,
            locally = { _, _ -> "http://127.0.0.1:8771/y/relayed.mp4" },
            lengthMsOf = { url ->
                asked += url
                5_400_000L
            },
        )

        p.play(request(sound = SoundSettings(boost = VolumeBoost.AUTO)))

        waitFor { p.durationMs != null }
        assertEquals(5_400_000L, p.durationMs)
        assertEquals(listOf("http://127.0.0.1:8771/y/relayed.mp4"), asked.toList())
    }

    @Test
    fun `a length that ffprobe could not give leaves the duration unknown`() {
        val ffmpeg = script("ffmpeg.sh", "sleep 5")
        val p = mpv("sleep 5", ffmpeg, lengthMsOf = { null })

        p.play(request(sound = SoundSettings(boost = VolumeBoost.AUTO)))
        Thread.sleep(300)

        assertNull(p.durationMs)
    }

    @Test
    fun `the link report counts the underruns mpv logged and says what the host measured`() {
        val sample = LinkSample(atSeconds = 2_000, rssi = -13, linkQuality = 255, txPower = 12)
        val processed = ProcessedSound("ffmpeg-not-used") { null }
        val p = MpvPlayer(
            "bar",
            dir,
            script("mpv.sh", "echo '[ao/pulse] Audio device underrun detected.'; echo again underrun; sleep 5"),
            processed,
            link = LinkProbe { sample },
            nowSeconds = { 2_006 },
        ).also { player = it }

        p.play(request())
        waitFor {
            val text = File(dir, "mpv-bar.log").takeIf { it.isFile }?.readText().orEmpty()
            text.lines().count { "underrun" in it } >= 2
        }
        val report = p.linkReport()

        assertTrue(report.toString(), report!!.startsWith("rssi=-13 lq=255 tx=12 (host sample 6s old"))
        assertTrue(report, "underruns=2 since the last line (2 in this play)" in report)
        assertTrue(p.linkReport()!!.contains("underruns=0 since the last line (2 in this play)"))
    }

    @Test
    fun `with nothing playing there is no link report`() {
        assertNull(mpv("sleep 5").linkReport())
    }
}

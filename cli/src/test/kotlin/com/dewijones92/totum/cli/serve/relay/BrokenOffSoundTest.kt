package com.dewijones92.totum.cli.serve.relay

import com.dewijones92.totum.cli.serve.cast.PiStreams
import com.dewijones92.totum.cli.serve.cast.StreamRelay
import com.dewijones92.totum.cli.serve.cast.doneWith
import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.cli.serve.speakers.MpvPlayer
import com.dewijones92.totum.cli.serve.targets.PlayRequest
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.playback.VolumeBoost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Callable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** The real ffmpeg and the real mpv, fed by a host that breaks off half way. */
class BrokenOffSoundTest {

    private enum class Source(
        val then: BreakingHost.Then = BreakingHost.Then.CLOSE,
        val marks: (nth: Int) -> Map<String, String> = { mapOf("ETag" to BreakingHost.TAG) },
    ) {
        WHOLE,
        HEALS,
        STAYS_BROKEN,
        RESET(then = BreakingHost.Then.RESET),
        STALLS(then = BreakingHost.Then.STALL),
        SCRATCHED,
        ANOTHER_FILE(marks = { nth -> mapOf("ETag" to "\"$nth\"") }),
        UNMARKED(marks = { emptyMap() }),
        UNMARKED_FOR_MPV(marks = { emptyMap() }),
    }

    private class Case(val kind: String, val source: Source, val piped: Boolean) {
        val name = "$kind-${source.name.lowercase()}-${if (piped) "ffmpeg" else "mpv"}"
        val finished = source !in setOf(Source.STAYS_BROKEN, Source.RESET, Source.STALLS, Source.ANOTHER_FILE)
        val makesSense = when (source) {
            Source.SCRATCHED -> kind == "mp3"
            Source.UNMARKED_FOR_MPV -> !piped
            else -> true
        }
    }

    private class Outcome(
        val case: Case,
        val failed: Boolean?,
        val seconds: Double,
        val player: MpvPlayer,
        val kept: Int,
    ) {
        private val why = player.failure
        private val cutShort = player.soundCutShort
        val right = failed == !case.finished && cutShort == failed && kept == 0 &&
            if (case.finished) seconds > SECONDS - SLACK_S else seconds in SLACK_S..SECONDS - SLACK_S

        override fun toString() = "${if (right) "ok   " else "WRONG"} ${case.name}: " +
            "$ending after %.1f s of sound, cut short: $cutShort, relay places kept: $kept ($why)".format(seconds)

        private val ending get() = when (failed) {
            true -> "failed"
            false -> "finished"
            null -> "never ended,"
        }
    }

    private val dir = Files.createTempDirectory("broken-off").toFile()

    private val sounds: Map<String, ByteArray> = mapOf(
        "mp3" to listOf("-c:a", "libmp3lame", "-b:a", "128k"),
        "m4a" to listOf("-c:a", "aac", "-b:a", "128k", "-movflags", "+faststart"),
        "webm" to listOf("-c:a", "libopus", "-b:a", "128k"),
    ).mapValues { (kind, how) -> made(kind, how) }

    private fun made(kind: String, how: List<String>): ByteArray {
        val file = File(dir, "tone.$kind")
        val command = listOf(
            "ffmpeg", "-v", "error", "-y", "-f", "lavfi", "-i", "sine=frequency=440:duration=$SECONDS",
            "-f", "lavfi", "-i", "anoisesrc=d=$SECONDS:a=0.2", "-filter_complex", "amix=2", "-ac", "2",
        )
        val run = ProcessBuilder(command + how + file.path).redirectErrorStream(true).start()
        val said = run.inputStream.bufferedReader().readText()
        assertTrue("ffmpeg is needed for this test (CI installs it): $said", run.waitFor(60, TimeUnit.SECONDS))
        assertEquals(said, 0, run.exitValue())
        return file.readBytes()
    }

    private fun scratched(sound: ByteArray) = sound.copyOf().also {
        it.fill(0x55, it.size / 2, it.size / 2 + SCRATCH_BYTES)
    }

    private fun hostOf(case: Case): BreakingHost {
        val whole = sounds.getValue(case.kind)
        val sound = if (case.source == Source.SCRATCHED) scratched(whole) else whole
        val half = sound.size / 2
        val broken = AtomicBoolean(false)
        val askedForTheRest = AtomicInteger()
        return BreakingHost { asked ->
            val crosses = (asked.from ?: 0) < half
            val breaks = when (case.source) {
                Source.WHOLE, Source.SCRATCHED -> false
                Source.HEALS, Source.UNMARKED -> crosses && broken.compareAndSet(false, true)
                Source.UNMARKED_FOR_MPV, Source.ANOTHER_FILE -> crosses
                Source.STAYS_BROKEN, Source.RESET, Source.STALLS -> true
            }
            val onlyMpvMayHaveIt = case.source == Source.UNMARKED_FOR_MPV && asked.from == half
            if (onlyMpvMayHaveIt && askedForTheRest.incrementAndGet() <= RelayedSound.TRIES_IN_A_ROW) {
                BreakingHost.Answer(503, emptyMap())
            } else {
                val end = if (breaks) half else sound.size
                BreakingHost.file(sound, asked, end, case.source.then, case.source.marks(asked.nth))
            }
        }
    }

    private fun mpvInto(sound: File): String = File(dir, "${sound.name}.sh").apply {
        writeText(
            """
            #!/bin/sh
            for a; do
              case "${'$'}a" in --audio-device=*) ;; *) set -- "${'$'}@" "${'$'}a" ;; esac
              shift
            done
            exec mpv --no-config --ao=pcm --ao-pcm-file="${sound.path}" --ao-pcm-waveheader=no \
              --audio-format=s16 --audio-samplerate=48000 --audio-channels=stereo "${'$'}@"
            """.trimIndent() + "\n",
        )
        setExecutable(true)
    }.path

    private fun soundOf(case: Case) = File(dir, "${case.name}.pcm")

    private fun play(case: Case, mpv: String): Outcome = hostOf(case).use { host ->
        val relay = StreamRelay(
            ordinary = OrdinarySounds(SourceFetch({ true }, readTimeoutMs = 1_000)),
            soundOf = { label, mayAskAgain -> RelayedSound(label, sleep = {}, mayAskAgain = mayAskAgain) },
        )
        val processed = ProcessedSound(weights = { null })
        val streams = PiStreams(processed, null, 0, relay)
        val player = MpvPlayer(
            case.name,
            dir,
            mpv,
            processed,
            streams::forSpeaker,
            lengthMsOf = { null },
            doneWith = streams::doneWith,
        )
        val ended = CompletableFuture<Boolean?>()
        player.onEnded = { failed -> ended.complete(failed) }
        val sound = if (case.piped) SoundSettings(boost = VolumeBoost.AUTO) else SoundSettings()
        player.play(PlayRequest(host.url("tone.${case.kind}"), "none", sound, 0, picture = false, title = "Tone"))
        try {
            val failed = ended.completeOnTimeout(null, LONGEST_S, TimeUnit.SECONDS).get()
            Outcome(case, failed, soundOf(case).length() / BYTES_PER_SECOND, player, streams.relayed)
        } finally {
            player.stop()
        }
    }

    @Test
    fun `a sound that broke off has failed, and a whole, healed or scratched one has finished`() {
        val cases = listOf("mp3", "m4a", "webm").flatMap { kind ->
            listOf(true, false).flatMap { piped ->
                Source.entries.map { Case(kind, it, piped) }.filter { it.makesSense }
            }
        }
        // A process that starts while a script is being written holds it open, and Linux does not run it then.
        val players = cases.associateWith { mpvInto(soundOf(it)) }
        val pool = Executors.newFixedThreadPool(AT_ONCE)

        val outcomes = pool.invokeAll(cases.map { Callable { play(it, players.getValue(it)) } }).map { it.get() }
        pool.shutdown()

        val table = outcomes.joinToString("\n")
        println(table)
        assertTrue("\n$table", outcomes.all { it.right })
    }

    private companion object {
        const val SECONDS = 30
        const val SLACK_S = 2.0
        const val SCRATCH_BYTES = 1_500
        const val BYTES_PER_SECOND = 192_000.0
        const val LONGEST_S = 120L
        const val AT_ONCE = 6
    }
}

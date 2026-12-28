package com.dewijones92.totum.cli.serve.cast.receivers

import com.dewijones92.totum.cli.serve.cast.ChromecastPlayer
import com.dewijones92.totum.cli.serve.cast.PiStreams
import com.dewijones92.totum.cli.serve.cast.piMediaTools
import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.cli.serve.targets.PlayRequest
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.playback.cast.CastFormat
import com.dewijones92.totum.playback.cast.control.OriginalFirst
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(Parameterized::class)
class EverythingPlaysOnAFussyReceiverTest(private val name: String) {

    private enum class Got { FILM, SONG, A_PLAIN_NO }

    private val taste = TASTES.single { it.name == name }

    @Before
    fun theMediaIsHere() = assumeTrue("no media was made for this", System.getenv(MEDIA) != null)

    @Test
    fun `each kind of file plays there as far as the device can, or ends in a plain no`() {
        val control = FussyReceiver(taste)
        val port = FIRST_PORT + TASTES.indexOf(taste)
        val work = File(wanted("TOTUM_RECEIVER_OUT"), "work-$port")
        val streams = PiStreams(ProcessedSound(), "http://127.0.0.1:$port", port, tools = piMediaTools(work))
        val player = ChromecastPlayer(taste.name, OriginalFirst(taste.name, control), streams)
        val wrong = MADE.keys.mapNotNull { file -> whatIsWrong(file, player, control)?.let { "$file: $it" } }

        assertEquals(taste.name, emptyList<String>(), wrong)
    }

    private fun whatIsWrong(file: String, player: ChromecastPlayer, control: FussyReceiver): String? {
        val ended = CopyOnWriteArrayList<Boolean>()
        player.onEnded = { ended += it }
        control.refused.clear()
        val made = MADE.getValue(file)
        val request = PlayRequest(
            File(wanted(MEDIA), file).path,
            "127.0.0.1",
            SoundSettings(),
            0,
            picture = made.picture != null,
            title = file,
        )
        player.play(request)
        val from = System.currentTimeMillis()
        while (control.plays == null && ended.isEmpty() && System.currentTimeMillis() - from < LIMIT_MS) {
            Thread.sleep(LOOK_MS)
        }
        val plays = control.plays
        val got = when {
            plays == null -> Got.A_PLAIN_NO
            plays.second.picture != null -> Got.FILM
            else -> Got.SONG
        }
        val badly = wronglyTold(plays != null, ended)
            ?: "wanted ${expected(made)}, got $got".takeIf { got != expected(made) }
            ?: plays?.let { (url, looked) -> Watched.whatIsWrong(url, looked, SECONDS) }
        say(file, "${badly ?: "right"}: $got as ${plays?.second ?: control.whyFailed?.why}; refused ${control.refused}")
        player.stop()
        return badly
    }

    private fun wronglyTold(plays: Boolean, ended: List<Boolean>): String? = when {
        ended.any { !it } -> "it was called played"
        !plays && ended.isEmpty() -> "nothing plays and nothing is said after ${LIMIT_MS}ms"
        plays && ended.isNotEmpty() -> "it plays and is called failed"
        else -> null
    }

    private fun expected(made: Made): Got {
        val readsPieces = "hls" in taste.files
        val asItIs = made.file in taste.files && made.sound in taste.sounds
        val shows = made.picture != null && made.picture in taste.pictures
        return when {
            shows && (asItIs || (readsPieces && made.picture in GO_IN_PIECES)) -> Got.FILM
            made.picture == null && asItIs -> Got.SONG
            readsPieces -> Got.SONG
            else -> Got.A_PLAIN_NO
        }
    }

    private class Made(val file: String, val picture: String?, val sound: String)

    companion object {
        private const val MEDIA = "TOTUM_FUSSY_MEDIA"
        private const val FIRST_PORT = 8110
        private const val SECONDS = 6.0
        private const val LIMIT_MS = 60_000L
        private const val LOOK_MS = 100L
        private val GO_IN_PIECES = setOf("h264", "hevc")

        private val MADE = mapOf(
            "h264-aac.mp4" to Made("mp4", "h264", "aac"),
            "h264-aac.mkv" to Made("matroska", "h264", "aac"),
            "h264-ac3.mkv" to Made("matroska", "h264", "ac3"),
            "h264-dts.mkv" to Made("matroska", "h264", "dts"),
            "h264-truehd.mkv" to Made("matroska", "h264", "truehd"),
            "h264-aac.ts" to Made("mpegts", "h264", "aac"),
            "h264-pcm.mov" to Made("mov", "h264", "pcm_s16le"),
            "h264-10.mkv" to Made("matroska", "h264-10", "aac"),
            "hevc-aac.mkv" to Made("matroska", "hevc", "aac"),
            "mpeg2-mp2.ts" to Made("mpegts", "mpeg2video", "mp2"),
            "mpeg4-mp3.avi" to Made("avi", "mpeg4", "mp3"),
            "wmv.wmv" to Made("asf", "wmv2", "wmav2"),
            "vp9-opus.webm" to Made("webm", "vp9", "opus"),
            "studio.flac" to Made("flac", null, "flac"),
            "song.opus" to Made("ogg", null, "opus"),
            "song.mp3" to Made("mp3", null, "mp3"),
            "song.wav" to Made("wav", null, "pcm_s24le"),
        )

        private val EVERY_FILE = MADE.values.map { it.file }.toSet() + "hls"
        private val EVERY_SOUND = MADE.values.map { it.sound }.toSet()

        private val TASTES = listOf(
            Taste("a TV for H.264 and AAC only", setOf("mp4", "mov", "hls"), setOf("h264"), setOf("aac")),
            Taste("a TV for pieces only", setOf("hls"), setOf("h264", "hevc"), setOf("aac", "ac3")),
            Taste(
                "an old TV that reads no pieces",
                setOf("mp4", "mov", "matroska", "mpegts", "mp3"),
                setOf("h264", "mpeg2video"),
                setOf("aac", "ac3", "mp2", "mp3"),
            ),
            Taste("a speaker", setOf("mp3", "mp4", "hls"), emptySet(), setOf("aac", "mp3")),
            Taste(
                "a box that plays everything",
                EVERY_FILE,
                MADE.values.mapNotNull { it.picture }.toSet(),
                EVERY_SOUND,
                CastFormat.HLS_FFMPEG,
            ),
        )

        private fun say(file: String, line: String) = synchronized(TASTES) {
            File(wanted("TOTUM_RECEIVER_OUT")).mkdirs()
            File(wanted("TOTUM_RECEIVER_OUT"), "fussy.txt").appendText("$file $line\n")
        }

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun tastes(): List<String> {
            if (System.getenv(MEDIA) != null) {
                Diag.sink = Diag.Sink { _, tag, message, error -> say("     ", "$tag $message ${error ?: ""}") }
            }
            return TASTES.map { it.name }
        }
    }
}

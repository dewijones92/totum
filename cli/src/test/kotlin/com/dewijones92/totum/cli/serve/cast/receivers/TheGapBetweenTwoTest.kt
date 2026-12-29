package com.dewijones92.totum.cli.serve.cast.receivers

import com.dewijones92.totum.cli.serve.cast.ChromecastPlayer
import com.dewijones92.totum.cli.serve.cast.PiStreams
import com.dewijones92.totum.cli.serve.cast.piMediaTools
import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.cli.serve.targets.TargetStream
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.CastItem
import com.dewijones92.totum.playback.cast.CastRung
import com.dewijones92.totum.playback.cast.control.OriginalFirst
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList

/** How long it is silent between two items of a queue, and which part of that is ours (ADR 349). */
class TheGapBetweenTwoTest {

    private enum class Two(val label: String) {
        SONGS_IN_PIECES("songs in pieces, as from YouTube"),
        SONG_FILES("songs, each a whole file"),
        FILMS_IN_PIECES("films in pieces, as from YouTube"),
        FILM_FILES("films, each a whole file"),
    }

    private class Asked(val what: String, val atMs: Long, val givenMs: Long)

    private class Parts(
        val silenceMs: Long?,
        val untilHeardMs: Long?,
        val untilSentMs: Long?,
        val untilTakenMs: Long?,
        val untilAskedMs: Long?,
        val untilGivenMs: Long?,
        val untilSoundMs: Long?,
    ) {
        val all = listOf(untilHeardMs, untilSentMs, untilTakenMs, untilAskedMs, untilGivenMs, untilSoundMs)
    }

    private val began = System.currentTimeMillis()
    private val asked = CopyOnWriteArrayList<Asked>()
    private val out by lazy { File(wanted("TOTUM_RECEIVER_OUT")).also { it.mkdirs() } }
    private val media by lazy { File(wanted("TOTUM_RECEIVER_MEDIA")) }
    private val host by lazy { wanted("TOTUM_RECEIVER_SEES_US_AT") }

    @Test
    fun `it says how long it is silent between two, and whose time that is`() {
        assumeTrue("no receiver was started for this", System.getenv("TOTUM_RECEIVER") != null)
        Diag.sink = Diag.Sink { _, tag, message, error -> note(tag, message, error) }
        val receiver = receiverNamed(wanted("TOTUM_RECEIVER"))
        val streams =
            PiStreams(ProcessedSound(), "http://$host:$STREAMS", STREAMS, tools = piMediaTools(File(out, "work")))
        val sent = NotesTheWay(receiver.control())
        val control = OriginalFirst(receiver.name, sent)
        val player = ChromecastPlayer(receiver.name, control, streams)
        check(runBlocking { control.reachable() }) { "${receiver.name} does not answer: ${control.whyUnreachable}" }
        FileWeb(media).start()
        say("== ${receiver.name}: ${takesANextOne()}")
        val table = File(out, "gaps.md").apply { writeText(HEAD) }
        val wrong = Ear.of(System.getenv("TOTUM_RECEIVER_EAR")).use { ear ->
            Two.entries.mapIndexedNotNull { number, two ->
                sent.sent.clear()
                asked.clear()
                val from = System.currentTimeMillis()
                val streamsOfIt = List(ITEMS) { streamOf(two, 1 + it % 2) }
                val problem = InAQueue(player, host, streamsOfIt, number + 1).use { queue ->
                    val stuck = queue.goesOnByItself(ITEMS * LONGEST_MS)
                    Thread.sleep(LAST_ONE_PLAYS_MS)
                    val heard = ear?.since(from).orEmpty()
                    val gaps = List(ITEMS - 1) { partsOf(it, heard, queue.ends, sent.sent) }
                    gaps.forEach { say("=> ${two.name}: ${it.silenceMs ?: "?"} ms silent, parts ${it.all}") }
                    table.appendText(row(two, gaps))
                    stuck ?: "not every change was heard".takeIf { ear != null && gaps.any { it.silenceMs == null } }
                }
                player.stop()
                Thread.sleep(LAST_ONE_PLAYS_MS)
                problem?.let { "${two.label}: $it" }
            }.also { say("the sound came with ${ear?.jumps ?: "no"} hole(s)") }
        }
        table.appendText("\n${takesANextOne()}. ${if (System.getenv("TOTUM_RECEIVER_EAR") == null) SAID else HEARD}\n")
        assertEquals(receiver.name, emptyList<String>(), wrong)
    }

    private fun partsOf(at: Int, heard: List<Ear.Block>, ends: List<Long>, sent: List<NotesTheWay.Sent>): Parts {
        val load = sent.getOrNull(at + 1)
        val runs = runsOf(heard)
        val lastSound = runs.getOrNull(at)?.last()?.endsMs
        val nextSound = runs.getOrNull(at + 1)?.first()?.atMs
        val piece = load?.let { loaded -> asked.firstOrNull { it.atMs >= loaded.atMs - EARLIER_MS } }
        fun since(from: Long?, to: Long?) = if (from == null || to == null) null else to - from
        return Parts(
            silenceMs = since(lastSound, nextSound),
            untilHeardMs = since(lastSound, ends.getOrNull(at)),
            untilSentMs = since(ends.getOrNull(at), load?.atMs),
            untilTakenMs = since(load?.atMs, load?.takenMs),
            untilAskedMs = since(load?.takenMs, piece?.atMs),
            untilGivenMs = since(piece?.atMs, piece?.givenMs),
            untilSoundMs = since(piece?.givenMs, nextSound),
        )
    }

    /** One run for each item: the same pitch, however often it stops for a moment. */
    private fun runsOf(heard: List<Ear.Block>): List<List<Ear.Block>> = buildList<MutableList<Ear.Block>> {
        heard.filter { it.pitch != null }.forEach { block ->
            if (lastOrNull()?.last()?.pitch == block.pitch) last() += block else add(mutableListOf(block))
        }
    }.filter { it.size * Ear.BLOCK_MS >= AN_ITEM_AT_LEAST_MS }

    private fun row(two: Two, gaps: List<Parts>): String {
        val silences = gaps.joinToString(" / ") { "${it.silenceMs ?: "?"}" }
        val parts = gaps.first().all.indices.map { n -> gaps.mapNotNull { it.all[n] }.sorted() }
            .joinToString(" | ") { it.getOrNull(it.size / 2)?.toString() ?: "?" }
        return "| ${two.label} | $silences | $parts |\n"
    }

    private fun streamOf(two: Two, number: Int): TargetStream = when (two) {
        Two.SONG_FILES -> TargetStream(File(media, "gap-$number.m4a").path)
        Two.FILM_FILES -> TargetStream(File(media, "gap-$number.mp4").path)
        Two.SONGS_IN_PIECES -> apart(number, listening = true)
        Two.FILMS_IN_PIECES -> apart(number, listening = false)
    }

    private fun apart(number: Int, listening: Boolean): TargetStream {
        val web = "http://$host:${FileWeb.PORT}/googlevideo.com"
        val picture = "$web/gap-$number-picture.mp4"
        val rungs = listOf(CastRung(picture, HEIGHT, "avc1.64001f"))
        return TargetStream(
            picture,
            CastItem(
                "gap-$number",
                picture,
                separateAudioUrl = "$web/gap-$number-sound.m4a",
                ladder = if (listening) emptyList() else rungs,
                durationMs = LENGTH_MS,
                listening = listening,
            ),
        )
    }

    private fun note(tag: String, message: String, error: Throwable?) {
        val now = System.currentTimeMillis()
        PIECE.find(message)?.destructured?.let { (what, tookMs) -> asked += Asked(what, now - tookMs.toLong(), now) }
        if ("of the original, range=" in message) asked += Asked("the original", now, now)
        say("      $tag $message ${error ?: ""}")
    }

    /** What the receiver's own description says, so nobody has to guess what it can do. */
    private fun takesANextOne(): String = runCatching {
        val at = URI(wanted("TOTUM_RECEIVER_DESCRIPTION"))
        val transport = at.toURL().readText().substringAfter("service:AVTransport").substringBefore("</service>")
        val actions = at.resolve(transport.substringAfter("<SCPDURL>").substringBefore("</SCPDURL>")).toURL().readText()
        if (">SetNextAVTransportURI<" in actions) OFFERS_NEXT else NO_NEXT
    }.getOrElse { "Its DLNA description could not be read: $it" }

    private fun say(line: String) = synchronized(this) {
        File(out, "gaps.txt").appendText("%8.3f %s\n".format((System.currentTimeMillis() - began) / 1000.0, line))
    }

    private companion object {
        const val STREAMS = 8099
        const val ITEMS = 4
        const val LENGTH_MS = 12_000L
        const val HEIGHT = 720
        const val LONGEST_MS = 40_000L
        const val LAST_ONE_PLAYS_MS = 3_000L
        const val AN_ITEM_AT_LEAST_MS = 1_000L
        const val EARLIER_MS = 50L
        const val OFFERS_NEXT = "It offers SetNextAVTransportURI"
        const val NO_NEXT = "It takes no next one over DLNA"
        const val HEARD = "The silence is measured in its sound. Each other part is the middle one of three, in ms"
        const val SAID = "Its sound could not be recorded here, so the silence is not known"
        val HEAD = "| two after each other | silent, ms (each time) | last sound to end heard | to load sent | " +
            "to load taken | to first piece asked | to piece given | to first sound |\n|${"---|".repeat(8)}\n"
        val PIECE = Regex("""GET ((?:audio|video)/\S+) in (\d+)ms""")
    }
}

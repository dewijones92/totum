package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.StepState
import com.dewijones92.totum.playback.cast.control.NoOriginal
import com.dewijones92.totum.playback.cast.control.TakesFile
import com.dewijones92.totum.playback.cast.control.TakesFiles
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class TheSoundIsMadeAnewTest {

    @Volatile private var boost: Byte = 0

    /** Each piece says how loud it was made. With [slow] one waits after it was made, before it can be given out. */
    private inner class Loudness : MadeInPieces {
        @Volatile var slow: CountDownLatch? = null
        val isMaking = CountDownLatch(1)
        override val pieces = 100
        override fun placeUs(piece: Int) = piece * 4_000_000L
        override fun askedFor(piece: Int) = placeUs(piece)
        override fun pastTheEnd(piece: Int, last: Int): ByteArray = error("there are enough")
        override fun make(first: Int, sourceUs: Long, trustedEndUs: Long?, run: PieceRun) {
            for (piece in first until pieces) {
                if (run.stale()) return
                val bytes = byteArrayOf(boost)
                isMaking.countDown()
                slow?.await(5, TimeUnit.SECONDS)
                run.publish(piece, bytes)
                run.waitWhileAhead(piece + 1)
            }
        }
    }

    private val making = Loudness()
    private val pieces = PiecesOnDemand("audio", "talk", making, waitMs = 10_000)
    private val port = TestPorts.free()
    private val tv = FakeCastTv()
    private val engines = mutableListOf<FakeAudioEngine>()
    private var failures = 0
    private val asked = CopyOnWriteArrayList<String>()
    private val server = CastStreamServer(
        engines = { FakeAudioEngine(100_000_000, segments = 6, failures).also(engines::add) },
        skipSilence = { false },
        host = FakeCastHost("http://pi:$port"),
        tvs = tv,
        tools = null,
        port = port,
    ).apply {
        firstSound = object : FirstSound {
            override fun asked(mediaId: String) = asked.add("asked $mediaId").let {}
            override fun given(mediaId: String) = asked.add("given $mediaId").let {}
        }
    }
    private val talk =
        CastItem("talk", "https://example.com/talk.mp3", listening = true, picture = Picture.NO, skipsSilence = true)

    @After
    fun tidy() {
        making.slow?.countDown()
        pieces.close()
        server.stopAll()
    }

    private fun soundOf(url: String, piece: Int): Int =
        fetchFrom("${url.substringBeforeLast('/')}/audio/$piece.m4s".replace("//pi:", "//127.0.0.1:")).first

    @Test
    fun `no piece that was made before is given out after it`() {
        assertEquals(0, pieces.get(5).single().toInt())
        assertEquals(0, pieces.get(6).single().toInt())
        boost = 1

        pieces.renew()

        assertEquals("made ahead", 1, pieces.get(7).single().toInt())
        assertEquals("kept behind", 1, pieces.get(5).single().toInt())
        assertEquals(1, pieces.get(6).single().toInt())
    }

    @Test
    fun `a request that waits at that moment gets a new piece, and not the one that was nearly ready`() {
        val nearlyReady = CountDownLatch(1)
        making.slow = nearlyReady
        val waiting = listOf(3, 4).map { CompletableFuture.supplyAsync { pieces.get(it).single().toInt() } }
        assertTrue(making.isMaking.await(5, TimeUnit.SECONDS))
        Thread.sleep(200)
        boost = 1

        pieces.renew()
        making.slow = null
        nearlyReady.countDown()

        assertEquals(listOf(1, 1), waiting.map { it.get(5, TimeUnit.SECONDS) })
    }

    @Test
    fun `the first piece a device asks for is told, and again after the sound was made anew or sent again`() {
        val first = server.urlFor(talk)!!
        assertEquals(SoundGiven(isAskedFor = false, cuts = true), server.soundOf("talk"))
        soundOf(first, 0)
        soundOf(first, 1)
        assertEquals(listOf("asked talk", "given talk"), asked)
        assertEquals(SoundGiven(isAskedFor = true, cuts = true), server.soundOf("talk"))

        server.renewSound("talk")
        assertEquals(SoundGiven(isAskedFor = false, cuts = true), server.soundOf("talk"))
        soundOf(first, 2)
        assertEquals(4, asked.size)

        val second = server.urlFor(talk)!!
        soundOf(first, 3)
        assertEquals("what is left over of the first sending says nothing", 4, asked.size)
        soundOf(second, 3)
        assertEquals(6, asked.size)
        assertNull("nothing of it is made here", server.soundOf("another-talk"))
    }

    @Test
    fun `it says whether silences are cut, and that they never are where a picture was meant`() {
        server.urlFor(talk.copy(skipsSilence = false))
        assertEquals(false, server.soundOf("talk")?.cuts)

        server.urlFor(talk.copy(neverCut = true))
        assertEquals(SoundGiven(isAskedFor = false, cuts = null), server.soundOf("talk"))
    }

    @Test
    fun `the silences of a sound file on this phone are cut too, known by its name or by its bytes`() {
        val file = File.createTempFile("a-talk", "").apply { writeText("only sound") }
        val here = CastItem("here", file.path, skipsSilence = true)
        server.urlFor(here.copy(picture = Picture.NO))
        assertEquals("by its name", true, server.soundOf("here")?.cuts)

        val takesNoFile = TakesFiles { TakesFile.No(NoOriginal.NOT_ON_ITS_LIST) }
        server.walk(WantedThere(here, "TV", CastFormat.HLS, takesNoFile))
        assertEquals("by its bytes", true, server.soundOf("here")?.cuts)

        server.urlFor(here)
        assertEquals("where nobody else looked at it, as for a Totum TV", true, server.soundOf("here")?.cuts)
        file.delete()
    }

    @Test
    fun `a film on this phone keeps its silences, whoever sends it`() {
        val film = File.createTempFile("a-film", "").apply { writeBytes("FLV".toByteArray() + byteArrayOf(1, 5)) }
        server.urlFor(CastItem("film", film.path, skipsSilence = true))
        assertNull(server.soundOf("film")?.cuts)
        film.delete()
    }

    @Test
    fun `sent again the place is the same one in the source, forwards and backwards`() {
        val first = server.urlFor(talk)!!
        soundOf(first, 0)
        val old = server.timelineFor("talk")!!
        old.anchor(tvUs = 40_000_000, sourceUs = 70_000_000)

        assertEquals(70_000L, server.leaveItsPieces("talk", tvMs = 40_000))
        assertNull("the old one says nothing about what comes", server.timelineFor("talk"))
        assertEquals("asked twice it is the same place", 70_000L, server.leaveItsPieces("talk", tvMs = 70_000))

        soundOf(server.urlFor(talk)!!, 70 / 4)
        val new = server.timelineFor("talk")!!
        listOf(70L, 74L, 30L, 0L).forEach { second ->
            val there = new.tvFor(second * 1_000_000)
            assertEquals("$second s", second * 1_000.0, new.sourceFor(there) / 1_000.0, 1_000.0)
        }
        assertEquals(70_000.0, new.sourceFor(70_000_000) / 1_000.0, 1_000.0)
    }

    @Test
    fun `it is told from its first step on, and not as something that went wrong`() {
        soundOf(server.urlFor(talk)!!, 0)
        tv.sendings("talk").done(StepKind.PLAYING, "talk")

        server.sameAgain("talk")
        assertEquals(StepState.Waiting, tv.told.single().steps.first { it.kind == StepKind.PLAYING }.state)
        server.urlFor(talk)

        assertEquals(emptyList<Any>(), tv.told.single().tried)
    }

    @Test
    fun `a first piece that fails is asked for, and the one after it is given`() {
        failures = 1
        val url = server.urlFor(talk)!!

        val answers = generateSequence { runCatching { soundOf(url, 0) }.getOrDefault(0) }
            .onEach { if (it != 200) Thread.sleep(50) }
            .take(100)
            .takeWhile { it != 200 }
            .toList()

        assertTrue("it never failed", answers.isNotEmpty())
        assertEquals(listOf("asked talk", "given talk"), asked)
        soundOf(url, 1)
        assertEquals("only the first one is told", 2, asked.size)
    }
}

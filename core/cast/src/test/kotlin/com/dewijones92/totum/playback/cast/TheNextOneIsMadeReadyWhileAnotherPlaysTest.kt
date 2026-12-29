package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.StepState
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.NoOriginal
import com.dewijones92.totum.playback.cast.control.Rung
import com.dewijones92.totum.playback.cast.control.TakesFile
import com.dewijones92.totum.playback.cast.control.TakesFiles
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TheNextOneIsMadeReadyWhileAnotherPlaysTest {

    private val port = TestPorts.free()
    private val tv = FakeCastTv()
    private val dir = Files.createTempDirectory("cast-next").toFile()
    private val laterOn = mutableListOf<() -> Unit>()
    private val engines = mutableListOf<FakeAudioEngine>()
    private val memory = SendingMemory()
    private val server = CastStreamServer(
        engines = { FakeAudioEngine().also(engines::add) },
        skipSilence = { false },
        host = FakeCastHost("http://pi:$port"),
        tvs = tv,
        tools = null,
        port = port,
        later = { _, work -> synchronized(laterOn) { laterOn += work } },
        ahead = {},
        memory = memory,
    )

    @After
    fun tidy() {
        server.stopAll()
        dir.deleteRecursively()
    }

    private val wholeFiles = TakesFiles { TakesFile.As(it.type) }
    private val onlyPieces = object : TakesFiles {
        override fun takes(file: FileKind) = TakesFile.As(file.type)
        override val takesNone = NoOriginal.THIS_WAY_CANNOT_CARRY_IT
    }

    private fun file(id: String): CastItem {
        val song = File(dir, "$id.mp3")
        song.writeBytes(checkNotNull(javaClass.getResourceAsStream("/cast/song.mp3")).use { it.readBytes() })
        return CastItem(id, song.path, listening = true, picture = Picture.NO)
    }

    private fun stream(id: String) =
        CastItem(id, "https://example.com/$id.mp3", listening = true, picture = Picture.NO)

    private fun walk(item: CastItem, takes: TakesFiles, early: Boolean = false) =
        server.walk(WantedThere(item, "TV", CastFormat.HLS, takes, early = early))

    private fun status(url: String) = fetchFrom(url.replace("http://pi:$port", "http://127.0.0.1:$port")).first

    private fun aWhileLater() = synchronized(laterOn) { laterOn.toList().also { laterOn.clear() } }.forEach { it() }

    private val shown get() = tv.told.map { it.itemId }

    @Test
    fun `a file that plays keeps its address until the next one begins`() {
        val plays = checkNotNull(walk(file("one"), wholeFiles).load("One", 0))
        val next = walk(file("two"), wholeFiles, early = true)
        aWhileLater()

        assertEquals(200, status(plays.url))
        assertEquals(200, status(checkNotNull(next.url)))

        val begun = checkNotNull(next.load("Two", 0))
        aWhileLater()
        assertEquals(404, status(plays.url))
        assertEquals(200, status(begun.url))
    }

    @Test
    fun `the card shows what plays, and the next one only once it begins`() {
        walk(stream("one"), onlyPieces).load("One", 0)
        val next = walk(stream("two"), onlyPieces, early = true)
        next.makeFirstPieces()

        assertEquals(listOf("one"), shown)

        next.load("Two", 0)
        assertEquals("two", shown.last())
        val steps = tv.told.last().steps.associate { it.kind to it.state }
        assertTrue("${steps[StepKind.MADE_READY]}", steps[StepKind.MADE_READY] is StepState.Done)
        assertEquals("the TV asked for nothing yet", StepState.Waiting, steps[StepKind.ASKED_TO_PLAY])
    }

    @Test
    fun `its first pieces are there before the TV asks, and are not made again`() {
        val next = walk(stream("two"), onlyPieces, early = true)
        assertEquals(0, engines.sumOf { it.plans.size })

        next.makeFirstPieces()
        assertEquals(1, engines.sumOf { it.plans.size })

        val base = checkNotNull(next.load("Two", 0)).url.substringBeforeLast('/')
        assertEquals(listOf(200, 200, 200), listOf("init.mp4", "0.m4s", "1.m4s").map { status("$base/audio/$it") })
        assertEquals(1, engines.sumOf { it.plans.size })
    }

    @Test
    fun `it is still there after many others were opened`() {
        val next = walk(stream("two"), onlyPieces, early = true)
        next.makeFirstPieces()

        repeat(9) { walk(stream("other $it"), onlyPieces) }

        assertEquals(200, status(checkNotNull(next.url)))
    }

    @Test
    fun `one that is thrown away and then played by hand is shown at once`() {
        walk(stream("two"), onlyPieces, early = true)
        server.release("two")
        assertTrue("$shown", "two" !in shown)

        walk(stream("two"), onlyPieces)
        assertEquals("two", shown.last())

        walk(stream("three"), onlyPieces, early = true)
        walk(stream("three"), onlyPieces)
        assertEquals("also when nobody threw it away first", "three", shown.last())
    }

    @Test
    fun `letting it go leaves alone what is open for another`() {
        val next = walk(stream("two"), onlyPieces, early = true)
        val file = walk(file("three"), wholeFiles, early = true)
        val played = checkNotNull(walk(stream("two"), onlyPieces).load("Two", 0))

        next.letGo()
        file.letGo()

        assertEquals(listOf(404, 404), listOf(next.url, file.url).map { status(checkNotNull(it)) })
        assertEquals(200, status(played.url))
        assertEquals(listOf("two"), shown)
    }

    @Test
    fun `what the TV refused of the item that plays is still remembered`() {
        val kind = FileKind("audio/mpeg")
        memory.refused("TV", null, kind, Rung.ORIGINAL)

        val next = walk(stream("two"), onlyPieces, early = true)
        memory.worked("TV", kind, Rung.PIECES)
        assertEquals(setOf(Rung.ORIGINAL), memory.refusedBy("TV", null, kind))

        val another = FileKind("audio/flac")
        memory.refused("TV", null, another, Rung.ORIGINAL)
        next.load("Two", 0)
        memory.worked("TV", another, Rung.PIECES)
        assertEquals("the item it was about is over", emptySet<Rung>(), memory.refusedBy("TV", null, another))
    }
}

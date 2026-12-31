package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetLook
import com.dewijones92.totum.data.targets.TargetPlayEntry
import com.dewijones92.totum.data.targets.TargetPlayJournal
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsJson
import com.dewijones92.totum.data.targets.toLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

class PlayJournalKeeperTest {

    private val dir = Files.createTempDirectory("plays").toFile()
    private val file = File(dir, "plays.jsonl")
    private var now = 1_000_000L
    private val tv = Target("lg", "LG TV", TargetKind.TV)

    private fun open() = PlayJournalKeeper.open(file) { now }

    private fun playing(id: String, target: Target = tv) =
        TargetState(target, entries = listOf(TargetEntry(podcastItem(id))), at = 0, playing = true)

    private fun PlayJournalKeeper.noteOne(state: TargetState) = noteOne("a test") { state.toLook() }

    private fun PlayJournalKeeper.noteWholeLook(looks: List<TargetLook>, why: String) = noteWholeLook(why) { looks }

    private fun ids(keeper: PlayJournalKeeper, after: Long = 0) = keeper.answer(after).plays.map { it.item.itemId }

    @Test
    fun `a play is kept with its device, its item and the time it was seen, and the file holds it`() {
        val keeper = open()

        keeper.noteOne(playing("a"))

        val play = keeper.answer(0).plays.single()
        assertEquals(1L, play.seq)
        assertEquals("lg", play.targetId)
        assertEquals("a", play.item.itemId)
        assertEquals(now, play.atMs)
        assertTrue(play.label, play.label.contains("LG TV"))
        assertEquals(2, file.readLines().size)
    }

    @Test
    fun `the same item still playing is one play, a new item is another`() {
        val keeper = open()

        keeper.noteOne(playing("a"))
        keeper.noteOne(playing("a"))
        keeper.noteOne(playing("b"))

        assertEquals(listOf("a", "b"), ids(keeper))
    }

    @Test
    fun `the first whole read only seeds, so what was already playing is not a new play`() {
        val keeper = open()

        keeper.noteWholeLook(listOf(playing("a").toLook()), "first")
        keeper.noteWholeLook(listOf(playing("a").toLook()), "second")
        keeper.noteWholeLook(listOf(playing("b").toLook()), "third")

        assertEquals(listOf("b"), ids(keeper))
    }

    @Test
    fun `a look that a request overtook is taken again, so neither item is counted twice`() {
        val keeper = open()
        keeper.noteWholeLook(emptyList(), "first")
        keeper.noteOne(playing("a"))

        var plays = "a"
        keeper.noteWholeLook("the Pi") {
            listOf(playing(plays).toLook()).also {
                if (plays == "a") {
                    plays = "b"
                    keeper.noteOne(playing("b"))
                }
            }
        }
        keeper.noteWholeLook(listOf(playing("b").toLook()), "the next one")

        assertEquals(listOf("a", "b"), ids(keeper))
    }

    @Test
    fun `a look at a device from before a request took hold does not make it forget what plays`() {
        val keeper = open()
        keeper.noteWholeLook(emptyList(), "first")

        var held = emptyList<TargetLook>()
        keeper.noteWholeLook("the Pi") {
            held.also {
                if (held.isEmpty()) {
                    held = listOf(playing("a").toLook())
                    keeper.noteOne(playing("a"))
                }
            }
        }
        keeper.noteWholeLook(held, "the next one")

        assertEquals(listOf("a"), ids(keeper))
    }

    @Test
    fun `a file whose rights cannot be changed is written anew for its owner only, with its plays`() {
        open().noteOne(playing("a"))
        Files.setPosixFilePermissions(file.toPath(), PosixFilePermissions.fromString("rw-rw-rw-"))
        val anothers = object : File(file.path) {
            override fun setReadable(readable: Boolean, ownerOnly: Boolean) = false
        }

        val keeper = PlayJournalKeeper.open(anothers) { now }

        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file.toPath())))
        assertEquals(listOf("a"), ids(keeper))
        assertEquals(listOf("a"), ids(open()))
    }

    @Test
    fun `nothing more is written where others can read it, and it is all there once the file can be replaced`() {
        open().noteOne(playing("a"))
        Files.setPosixFilePermissions(file.toPath(), PosixFilePermissions.fromString("rw-rw-rw-"))
        val before = file.readText()
        val inTheWay = File(dir, "plays.jsonl.next/full").apply { mkdirs() }.parentFile
        val anothers = object : File(file.path) {
            override fun setReadable(readable: Boolean, ownerOnly: Boolean) = false
        }

        val keeper = PlayJournalKeeper.open(anothers) { now }
        keeper.noteOne(playing("b"))
        assertEquals(before, file.readText())

        inTheWay.deleteRecursively()
        keeper.noteOne(playing("c"))
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file.toPath())))
        assertEquals(listOf("a", "b", "c"), ids(open()))
    }

    @Test
    fun `a restart keeps the plays and carries on from the next number`() {
        val first = open()
        first.noteOne(playing("a"))
        first.noteOne(playing("b"))
        val epoch = first.answer(0).epoch

        val second = open()
        second.noteOne(playing("c"))

        val answer = second.answer(0)
        assertEquals(epoch, answer.epoch)
        assertEquals(listOf(1L, 2L, 3L), answer.plays.map { it.seq })
        assertEquals(3L, answer.latest)
    }

    @Test
    fun `a restart after everything aged out still never takes a number back`() {
        val first = open()
        first.noteOne(playing("a"))
        first.noteOne(playing("b"))
        now += TargetPlayJournal.MAX_AGE_MS + 1_000

        val second = open()

        assertEquals(emptyList<String>(), ids(second))
        assertEquals(2L, second.answer(0).latest)
        second.noteOne(playing("c"))
        assertEquals(listOf(3L), second.answer(0).plays.map { it.seq })
    }

    @Test
    fun `over the cap the oldest go, in the file too, and the numbers keep climbing`() {
        val keeper = open()

        repeat(TargetPlayJournal.MAX_PLAYS + 5) { keeper.noteOne(playing("p$it")) }

        val held = file.readLines().drop(1).map { TargetsJson.decodeFromString(TargetPlayEntry.serializer(), it) }
        assertEquals(TargetPlayJournal.MAX_PLAYS, held.size)
        assertEquals(6L, held.first().seq)
        assertEquals((TargetPlayJournal.MAX_PLAYS + 5).toLong(), held.last().seq)
        assertEquals((TargetPlayJournal.MAX_PLAYS + 5).toLong(), keeper.answer(0).latest)
    }

    @Test
    fun `a play older than thirty days is pruned the next time one arrives`() {
        val keeper = open()
        keeper.noteOne(playing("old"))
        now += TargetPlayJournal.MAX_AGE_MS + 1_000

        keeper.noteOne(playing("new"))

        assertEquals(listOf("new"), ids(keeper))
        assertEquals(
            listOf("new"),
            file.readLines().drop(1).map {
                TargetsJson.decodeFromString(TargetPlayEntry.serializer(), it).item.itemId
            }
        )
    }

    @Test
    fun `a torn last line is skipped and the plays before it are kept`() {
        val first = open()
        first.noteOne(playing("a"))
        file.appendText("{\"seq\":2,\"targetId\":\"lg\",\"lab")

        val second = open()

        assertEquals(listOf("a"), ids(second))
        second.noteOne(playing("b"))
        assertEquals(listOf("a", "b"), ids(second))
        assertEquals("a play after a torn line must not be glued onto it", listOf("a", "b"), ids(open()))
    }

    @Test
    fun `a play whose line could not be appended is not given its number again after a restart`() {
        val first = open()
        first.noteOne(playing("a"))
        file.setWritable(false)
        first.noteOne(playing("b"))
        file.setWritable(true)
        val handedOut = first.answer(0).latest

        val second = open()
        second.noteOne(playing("c"))

        assertEquals(2L, handedOut)
        val after = second.answer(handedOut)
        assertEquals(
            "c is collected by a phone whose cursor is $handedOut",
            listOf("c"),
            after.plays.map { it.item.itemId }
        )
        assertTrue(after.plays.single().seq > handedOut)
    }

    @Test
    fun `a file with no readable header is kept aside and a new log with a new epoch starts`() {
        file.writeText("this is not a journal\n")

        val keeper = open()

        val answer = keeper.answer(0)
        assertEquals(emptyList<String>(), ids(keeper))
        assertEquals(0L, answer.latest)
        assertTrue(dir.listFiles().orEmpty().any { it.name.startsWith("plays.jsonl") && it.name != "plays.jsonl" })
        assertTrue(file.readLines().first().contains(answer.epoch))
    }

    @Test
    fun `two fresh starts have different epochs so a phone can tell the log was lost`() {
        val one = PlayJournalKeeper.open(File(dir, "one.jsonl")) { now }
        val two = PlayJournalKeeper.open(File(dir, "two.jsonl")) { now }

        assertNotEquals(one.answer(null).epoch, two.answer(null).epoch)
    }

    @Test
    fun `asking with no cursor answers the head and no plays`() {
        val keeper = open()
        keeper.noteOne(playing("a"))

        val head = keeper.answer(null)

        assertEquals(emptyList<TargetPlayEntry>(), head.plays)
        assertEquals(1L, head.latest)
    }

    @Test
    fun `plays on two targets keep their own labels`() {
        val keeper = open()
        val bar = Target("bar", "Soundbar", TargetKind.SPEAKER)

        keeper.noteOne(playing("a", tv))
        keeper.noteOne(playing("b", bar))

        val plays = keeper.answer(0).plays
        assertEquals(listOf("lg", "bar"), plays.map { it.targetId })
        assertNotEquals(plays[0].label, plays[1].label)
    }
}

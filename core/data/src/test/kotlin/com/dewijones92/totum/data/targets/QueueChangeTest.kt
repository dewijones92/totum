package com.dewijones92.totum.data.targets

import com.dewijones92.totum.data.backup.BackupItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QueueChangeTest {

    private fun row(id: String, title: String = "Title $id") =
        TargetEntry(BackupItem(id, "src", title, contentKind = "STANDARD", playbackType = "AUDIO"))

    private fun rows(ids: String) = ids.map { row(it.toString()) }

    private fun change(old: List<TargetEntry>, new: List<TargetEntry>) = checkNotNull(QueueChange.between(7, old, new))

    @Test
    fun `one new row between two stretches that stayed`() {
        val change = change(rows("abcde"), rows("abXcde"))

        assertEquals(
            listOf(QueuePart.Keep(0, 2), QueuePart.Rows(rows("X")), QueuePart.Keep(2, 3)),
            change.parts,
        )
        assertEquals(rows("abXcde"), change.appliedTo(rows("abcde")))
    }

    @Test
    fun `a move, a removal, a turned round list and an emptied front send no rows`() {
        listOf("bcdea", "acde", "edcba", "de").forEach { new ->
            val change = change(rows("abcde"), rows(new))

            assertEquals(new, 0, change.rowsSent)
            assertEquals(new, rows(new), change.appliedTo(rows("abcde")))
        }
    }

    @Test
    fun `a row with the same id and another length, picture or title is sent again`() {
        val old = rows("abc")
        val changed = listOf(
            old[1].copy(item = old[1].item.copy(durationMs = 90_000)),
            old[1].copy(item = old[1].item.copy(thumbnailUrl = "https://img.example.org/b.jpg")),
            row("b", title = "Its new title"),
            old[1].copy(groupTitle = "A group"),
        )

        changed.forEach { b ->
            val new = listOf(old[0], b, old[2])
            val change = change(old, new)
            assertEquals(1, change.rowsSent)
            assertEquals(new, change.appliedTo(old))
        }
    }

    @Test
    fun `any list becomes any other`() {
        val random = Random(SEED)
        repeat(ROUNDS) {
            val first = rows("abcdefghijklmnopqrstuvwxyz")
            val pool = first.map { if (random.nextInt(9) == 0) row(it.item.itemId, "Z") else it }
            val old = first.shuffled(random).take(random.nextInt(26))
            val edited = pool.filter { now -> old.any { it.item.itemId == now.item.itemId } && random.nextInt(4) > 0 }
                .shuffled(random).toMutableList()
            pool.filter { it !in edited && random.nextInt(6) == 0 }
                .forEach { edited.add(random.nextInt(edited.size + 1), it) }

            val change = QueueChange.between(7, old, edited)

            if (change == null) {
                assertTrue("nothing stayed", edited.none { it in old })
            } else {
                assertEquals(edited, change.appliedTo(old))
                assertEquals("only what is new is sent", edited.count { it !in old }, change.rowsSent)
            }
        }
    }

    @Test
    fun `a list with nothing left of the old one is no change`() {
        assertNull(QueueChange.between(7, rows("abc"), rows("xyz")))
        assertNull(QueueChange.between(7, emptyList(), rows("xyz")))
        assertNull(QueueChange.between(7, rows("abc"), emptyList()))
    }

    @Test
    fun `on another list than the Pi had it gives nothing, never a wrong list`() {
        val change = change(rows("abcde"), rows("abXcde"))

        assertNull("other rows", change.appliedTo(rows("abced")))
        assertNull("too few rows", change.appliedTo(rows("abc")))
        assertNull(
            "the same ids, one with an old title",
            change.appliedTo(rows("abcd") + row("e", title = "Its old title")),
        )
        assertNull("a wrong number", change.copy(check = change.check + 1).appliedTo(rows("abcde")))
        assertNull(
            "a stretch that cannot be",
            change.copy(parts = listOf(QueuePart.Keep(1, Int.MAX_VALUE))).appliedTo(rows("abcde")),
        )
    }

    @Test
    fun `it reads back from its JSON as it was`() {
        val change = change(rows("abcde"), rows("abXcde"))
        val text = TargetsJson.encodeToString(QueueChange.serializer(), change)

        assertEquals(change, TargetsJson.decodeFromString(QueueChange.serializer(), text))
        assertTrue(text, """{"type":"keep","from":0,"count":2}""" in text)
    }

    @Test
    fun `the number for a row notices each of its fields`() {
        val item = BackupItem("id", "src", "Title", contentKind = "STANDARD", playbackType = "AUDIO")
        val plain = TargetEntry(item)
        val others = listOf(
            item.copy(itemId = "x"), item.copy(sourceId = "x"), item.copy(title = "x"), item.copy(author = "x"),
            item.copy(thumbnailUrl = "x"), item.copy(mediaUrl = "x"), item.copy(contentKind = "x"),
            item.copy(playbackType = "x"), item.copy(handle = "x"), item.copy(durationMs = 1),
            item.copy(sourceUrl = "x"), item.copy(membersOnly = true), item.copy(publisher = "x"),
            item.copy(albumId = "x"), item.copy(albumTitle = "x"), item.copy(publishedAtMs = 1),
            item.copy(publishedText = "x"), item.copy(viewsText = "x"),
        ).map { TargetEntry(it) } + listOf(
            plain.copy(groupId = "x"), plain.copy(groupTitle = "x"), plain.copy(addedBy = "x"),
            plain.copy(reportsToYouTube = true), plain.copy(loop = true), plain.copy(addedAtMs = 1),
        )

        others.forEach { assertNotEquals("$it", QueueChange.checkOf(listOf(plain)), QueueChange.checkOf(listOf(it))) }
        assertEquals("each its own number", others.size, others.map { QueueChange.checkOf(listOf(it)) }.toSet().size)
    }

    @Test
    fun `the number stays what it was, or a phone and a Pi of different versions never agree`() {
        val item = BackupItem(
            itemId = "a",
            sourceId = "feed",
            title = "One",
            author = "Ann",
            mediaUrl = "https://example.com/a.mp3",
            contentKind = "STANDARD",
            playbackType = "PODCAST",
            durationMs = 60_000,
            publishedAtMs = 1_766_620_800_000,
        )
        val row = TargetEntry(item, addedBy = "Pixel", loop = true, addedAtMs = 1_766_707_200_000)

        assertEquals(685_218_480L, QueueChange.checkOf(listOf(row)))
        assertEquals(685_221_219_873_917L, QueueChange.checkOf(listOf(row, row)))
    }

    private companion object {
        const val SEED = 345
        const val ROUNDS = 500
    }
}

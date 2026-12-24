package com.dewijones92.totum.data.queue

import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.queue.fake.QueueEditCases
import com.dewijones92.totum.data.queue.fake.ids
import com.dewijones92.totum.data.targets.TargetsJson
import org.junit.Assert.assertEquals
import org.junit.Test

class QueueEditTest {

    private val start = QueueEditCases.start

    private fun QueueSnapshot.after(edit: QueueEdit) = applying(edit, "a test")

    private fun QueueSnapshot.dragged(fromKey: String, toKey: String): QueueEdit = editFor(dragMove(fromKey, toKey))!!

    @Test
    fun `every edit gives the order the table names`() {
        QueueEditCases.all.forEach { case ->
            assertEquals(case.name, case.order, start.after(case.edit).ids())
        }
    }

    @Test
    fun `an edit never drops, repeats or invents a row unless that is what it is for`() {
        val changesWhatIsHeld = setOf(
            QueueEdit.Remove::class,
            QueueEdit.RemoveGroup::class,
            QueueEdit.Clear::class,
            QueueEdit.PutBack::class,
        )
        QueueEditCases.all.filterNot { it.edit::class in changesWhatIsHeld }.forEach { case ->
            assertEquals(case.name, start.ids().sorted(), start.after(case.edit).ids().sorted())
        }
    }

    @Test
    fun `every edit survives the trip to the Pi`() {
        QueueEditCases.all.forEach { case ->
            val json = TargetsJson.encodeToString(QueueEdit.serializer(), case.edit)
            assertEquals(case.name, case.edit, TargetsJson.decodeFromString(QueueEdit.serializer(), json))
        }
    }

    @Test
    fun `a move applied twice is the move applied once, so a preview can be laid over a fresher list`() {
        val moves = listOf(
            QueueEdit.Move("e", "a", after = false),
            QueueEdit.MoveGroup("group:d", "a", after = true),
            QueueEdit.MoveToEdge(listOf("d1", "c"), top = true),
            QueueEdit.SetOrder(listOf("e", "d2", "a")),
            QueueEdit.CurrentAfter("d1"),
            QueueEdit.InOrder(listOf("e", "c")),
        )
        moves.forEach { edit ->
            val once = start.after(edit)
            assertEquals(edit.summary, once.ids(), once.after(edit).ids())
        }
    }

    @Test
    fun `a drag becomes one edit that names its new neighbour, whichever way it went`() {
        assertEquals(QueueEdit.Move("a", "c", after = true), start.dragged("a", "c"))
        assertEquals(QueueEdit.Move("e", "c", after = false), start.dragged("e", "c"))
        assertEquals(
            QueueEdit.MoveGroup("group:d", "a", after = true),
            start.dragged(queueGroupHeaderKey("group:d"), "b2"),
        )
        assertEquals(
            QueueEdit.MoveGroup("group:b", "a", after = false),
            start.dragged(queueGroupHeaderKey("group:b"), "a"),
        )
    }

    @Test
    fun `a group dragged over a row lands where the live move puts it`() {
        listOf("a", "c", "d1", "e").forEach { over ->
            val live = start.movingGroupPast("group:b", start.ids().indexOf(over))
            val dragged = start.dragged(queueGroupHeaderKey("group:b"), over)
            assertEquals("over $over", live.ids(), start.after(dragged).ids())
        }
    }

    @Test
    fun `a move beside a row that has left changes nothing`() {
        assertEquals(start, start.after(QueueEdit.Move("a", "gone", after = true)))
        assertEquals(start, start.after(QueueEdit.MoveGroup("group:gone", "a", after = true)))
    }

    @Test
    fun `an undone removal goes back above the playing item, which stays the playing item`() {
        val without = start.after(QueueEdit.Remove(listOf("a")))
        val back = without.after(QueueEdit.PutBack(QueueEditCases.playable("a").toBackup(), at = 0))

        assertEquals(start.ids(), back.ids())
        assertEquals("b1", back.current?.item?.item?.id?.value)
    }
}

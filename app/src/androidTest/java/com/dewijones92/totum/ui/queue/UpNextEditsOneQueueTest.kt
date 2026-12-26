package com.dewijones92.totum.ui.queue

import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.fake.QueueEditCases
import com.dewijones92.totum.queue.EditableQueue
import com.dewijones92.totum.queue.EditedQueue
import com.dewijones92.totum.tell.Teller
import com.dewijones92.totum.ui.common.SnackbarOffers
import com.dewijones92.totum.ui.queueControls
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Test

class UpNextEditsOneQueueTest {

    private class Recording : EditableQueue {
        val edits = mutableListOf<QueueEdit>()
        override val name = "a test"

        override fun now(): QueueSnapshot = QueueEditCases.start

        override fun can(edit: QueueEdit): Boolean = true

        override fun edit(edit: QueueEdit, beforePlaying: (QueueSnapshot) -> Unit): EditedQueue? {
            edits += edit
            return null
        }
    }

    private val queue = Recording()
    private val played = mutableListOf<String>()
    private val controls = queueControls(
        QueueEditCases.start.upNext,
        QueueChanges(
            queue,
            SnackbarOffers(Teller(CoroutineScope(Dispatchers.Main), toast = {})),
            InstrumentationRegistry.getInstrumentation().targetContext,
        ),
    ) { played += it.item.item.id.value }

    @Test
    fun everyActionOnAnUpNextRowNamesTheItemItIsAbout() {
        controls.onPlay(1)
        controls.onRemove(0)
        controls.onMoveToEdge?.invoke(2, true)
        controls.onPlayInstead?.invoke(3)
        controls.onPlayingAfterThis?.invoke(4)

        assertEquals(listOf("b2", "c", "d1", "d2", "e"), controls.upNext.map { it.item.item.id.value })
        assertEquals(listOf("c"), played)
        assertEquals(
            listOf(
                QueueEdit.Remove(listOf("b2")),
                QueueEdit.MoveToEdge(listOf("d1"), top = true),
                QueueEdit.PlayInstead("d2"),
                QueueEdit.CurrentAfter("e"),
            ),
            queue.edits,
        )
    }

    @Test
    fun aRowThatIsNotThereDoesNothing() {
        controls.onPlay(9)
        controls.onRemove(-1)

        assertEquals(emptyList<String>(), played)
        assertEquals(emptyList<QueueEdit>(), queue.edits)
    }
}

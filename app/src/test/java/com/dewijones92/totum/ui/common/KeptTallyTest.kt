package com.dewijones92.totum.ui.common

import com.dewijones92.totum.domain.CopyForm
import com.dewijones92.totum.domain.CopyPlace
import com.dewijones92.totum.domain.KeptCopy
import com.dewijones92.totum.domain.KeptWhere
import com.dewijones92.totum.domain.OfflineCount
import com.dewijones92.totum.pins.PinHolding
import org.junit.Assert.assertEquals
import org.junit.Test

class KeptTallyTest {

    private val tally = KeptTally()
    private val phone = KeptCopy(CopyPlace.PHONE, CopyForm.VIDEO)
    private val pi = KeptCopy(CopyPlace.PI, CopyForm.VIDEO)

    @Test
    fun `each kind of place counts what it last said of each thing, and names none of them`() {
        tally.note(ShownOn.CARD, "a", KeptAnswer.NOT_SAVED)
        tally.note(ShownOn.CARD, "b", KeptAnswer.NOT_SAVED)
        tally.note(ShownOn.CARD, "c", KeptAnswer.PI)
        tally.note(ShownOn.ROW, "a", KeptAnswer.NOT_SAVED)

        tally.note(ShownOn.CARD, "a", KeptAnswer.PHONE)

        assertEquals(
            mapOf("kept.row" to "not saved=1", "kept.card" to "phone=1, pi=1, not saved=1"),
            tally.diagnostics(),
        )
    }

    @Test
    fun `a long scroll is remembered only so far back`() {
        repeat(KeptTally.MOST_REMEMBERED + 5) { tally.note(ShownOn.ROW, "$it", KeptAnswer.NOT_SAVED) }

        assertEquals("not saved=${KeptTally.MOST_REMEMBERED}", tally.diagnostics()["kept.row"])
    }

    @Test
    fun `the answers for an item`() {
        assertEquals(KeptAnswer.PHONE, KeptWhere.Here(listOf(phone)).answer())
        assertEquals(KeptAnswer.PI, KeptWhere.Here(listOf(pi)).answer())
        assertEquals(KeptAnswer.BOTH, KeptWhere.Here(listOf(phone, pi)).answer())
        assertEquals(KeptAnswer.NOT_KNOWN, KeptWhere.NotKnown.answer())
        assertEquals(KeptAnswer.ASKING, KeptWhere.Asking.answer())
    }

    @Test
    fun `the answers for a collection`() {
        assertEquals(KeptAnswer.NONE_HERE, PinHolding.OnlyHere(phone = 0, pi = 0, songs = true).answer())
        assertEquals(KeptAnswer.SOME_HERE, PinHolding.OnlyHere(phone = 0, pi = 1, songs = true).answer())
        assertEquals(KeptAnswer.SOME_HERE, PinHolding.Whole(OfflineCount(3, 1, 0), unplayed = 2).answer())
        assertEquals(KeptAnswer.STREAMS, PinHolding.Streams.answer())
        assertEquals(KeptAnswer.CANNOT_TELL, PinHolding.CannotTell.answer())
    }
}

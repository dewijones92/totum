package com.dewijones92.totum.ui.inbox

import com.dewijones92.totum.data.home.PiReach
import org.junit.Assert.assertEquals
import org.junit.Test

class NewFromPhonesNoticeTest {

    @Test
    fun `a Pi that answered no such route is shown as needing an update, never as nothing new`() {
        assertEquals(NewFromPhonesNotice.PI_TOO_OLD, newFromPhonesNotice(PiReach.TOO_OLD, held = 0))
    }

    @Test
    fun `a Pi too old is still said when older items are held`() {
        assertEquals(NewFromPhonesNotice.PI_TOO_OLD, newFromPhonesNotice(PiReach.TOO_OLD, held = 3))
    }

    @Test
    fun `an empty list from a Pi that answered is nothing new`() {
        assertEquals(NewFromPhonesNotice.NOTHING_NEW, newFromPhonesNotice(PiReach.REACHED, held = 0))
        assertEquals(NewFromPhonesNotice.NOTHING_NEW, newFromPhonesNotice(null, held = 0))
    }

    @Test
    fun `a list with items and a Pi that is fine shows no notice`() {
        assertEquals(NewFromPhonesNotice.NONE, newFromPhonesNotice(PiReach.REACHED, held = 2))
        assertEquals(NewFromPhonesNotice.NONE, newFromPhonesNotice(PiReach.NO_ANSWER, held = 2))
    }
}
